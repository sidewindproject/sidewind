#!/usr/bin/env python3
"""Sidekick uses the app on an emulator like a person would, and watches its logs.

    sidekick.py [--parts PART ...] [--minutes N] [--out FOLDER] <apk>

CI runs it on each pull request, in the sidekick jobs. It needs Python, a JDK, the
Android SDK and one running emulator with root (the "default" system images have
it), and it installs the APK and clears its data, so don't point it at your own
phone. ScreenReader.java, next to this file, tells it what is on the screen.

1. Guided checks: Sidewind's own features are used step by step, and have to do
   what they should.
2. Crawl: from each part of the app, presses (and long-presses) every button it
   can find, once, and types into text fields. Each new kind of screen is also
   rotated. What there was no time for is in the report.
3. Random taps, swipes and rotations, the same ones each time.

It fails if the app crashes or freezes, if it catches an error that is a bug (such
as a null pointer) and offers to report it, or if a guided check fails. What
depends on a website answering is reported as "not checked" when the site doesn't,
as YouTube often refuses CI servers. Errors that a website can cause are listed
without failing. It also fails if Sidekick itself didn't work: if it could not read
the screen or the log, or not open a part of the app.

The output folder gets report.md, steps.txt, logcat.txt and a screenshot of each
different screen.
"""

import argparse
import collections
import glob
import os
import queue
import re
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import xml.etree.ElementTree as ElementTree

CLASSES = "org.schabi.newpipe"
YOUTUBE_VIDEO = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
YOUTUBE_CHANNEL = "https://www.youtube.com/@BlenderOfficial"
YOUTUBE_PLAYLIST = "https://www.youtube.com/playlist?list=PLa1F2ddGya_-UvuAqHAksYnB0qL9yWDO6"
CCC_VIDEO = "https://media.ccc.de/v/36c3-10652-bahnmining_-_punktlichkeit_ist_eine_zier"

MAX_SCREENSHOTS = 150
RANDOM_EVENTS = 2000
# fewer presses than this means Sidekick was stuck, not that the app is fine
MIN_PRESSES = 40


# Sidewind's own buttons, which are pressed before the others next to them
OWN_FEATURES = ("sponsorblock", "sleep timer", "subscribe to playlist")

PARTS = ("checks", "video", "settings", "main", "youtube-video", "youtube-channel",
         "youtube-playlist", "downloads", "about", "random")


class NotChecked(Exception):
    """Something outside the app, such as a website, kept a check from being made."""


class CheckFailed(Exception):
    """The app didn't do what it should."""


class Adb:
    def run(self, *args, timeout=60):
        try:
            result = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
        except subprocess.TimeoutExpired:
            return ""
        return (result.stdout + result.stderr).decode("utf-8", "replace")

    def shell(self, *args, timeout=60):
        return self.run("shell", *args, timeout=timeout)

    def screenshot(self, path):
        try:
            result = subprocess.run(["adb", "exec-out", "screencap", "-p"],
                                    capture_output=True, timeout=30)
        except subprocess.TimeoutExpired:
            return
        if result.stdout.startswith(b"\x89PNG"):
            with open(path, "wb") as file:
                file.write(result.stdout)


class ScreenReader:
    """Runs ScreenReader.java on the emulator and asks it what is on the screen.

    If it doesn't work, read() returns None, and the much slower uiautomator is used, which
    presses too few buttons in the time there is. So the run goes on, but fails.
    """

    ON_DEVICE = "/data/local/tmp/sidekick-screen-reader.jar"
    SCREENSHOTS = "/data/local/tmp/sidekick-screenshots"
    MAX_STARTS = 5

    def __init__(self, adb, out):
        self.adb = adb
        self.errors = os.path.join(out, "screen-reader.txt")
        self.process = None
        self.answers = None
        self.starts = 0
        self.broken = ""  # why it isn't used

    def install(self):
        self.adb.shell(f"rm -rf {self.SCREENSHOTS}; mkdir {self.SCREENSHOTS}")
        try:
            self.build()
        except (OSError, subprocess.SubprocessError) as e:
            output = getattr(e, "output", None) or b""
            self.give_up(f"it could not be built: {e} {output.decode('utf-8', 'replace')}")

    def build(self):
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
        level = self.adb.shell("getprop", "ro.build.version.sdk").strip()
        android = os.path.join(sdk, "platforms", f"android-{level}", "android.jar")
        tools = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "d8")),
                       key=lambda path: [int(n) for n in re.findall(
                           r"\d+", os.path.basename(os.path.dirname(path)))])
        if not tools:
            raise OSError(f"no build-tools in the Android SDK at {sdk!r}")
        source = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ScreenReader.java")

        def run(*command):
            subprocess.run(command, check=True, timeout=120,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

        with tempfile.TemporaryDirectory() as folder:
            jar = os.path.join(folder, "reader.jar")
            run("javac", "--release", "11", "-nowarn", "-cp", android, "-d", folder, source)
            run(tools[-1], "--min-api", level, "--lib", android, "--output", jar,
                *glob.glob(os.path.join(folder, "*.class")))
            run("adb", "push", jar, self.ON_DEVICE)

    def give_up(self, why):
        self.broken = why
        print(f"The screen reader can't be used, so this will be slow: {why}", flush=True)

    def start(self):
        if self.broken:
            return False
        if self.starts == self.MAX_STARTS:
            self.give_up(f"it stopped {self.starts} times, see screen-reader.txt and logcat.txt")
            return False
        self.starts += 1
        with open(self.errors, "ab") as errors:
            self.process = subprocess.Popen(
                ["adb", "shell", "-T", f"CLASSPATH={self.ON_DEVICE} app_process / ScreenReader"],
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=errors)
        self.answers = queue.Queue()
        threading.Thread(target=self.pump, args=(self.process, self.answers), daemon=True).start()
        if self.next_answer(30) == "ready":
            return True
        self.stop()
        return self.start()

    @staticmethod
    def pump(process, answers):
        for line in process.stdout:
            answers.put(line.decode("utf-8", "replace").strip())
        answers.put(None)  # it stopped

    def next_answer(self, timeout):
        try:
            return self.answers.get(timeout=timeout)
        except queue.Empty:
            return None

    def stop(self):
        self.process.kill()
        self.process.wait()
        self.process = None
        # only one program at a time may read the screen, so none can be left running
        self.adb.shell("pkill", "-f", "'[S]creenReader'")

    def read(self):
        return self.ask("read")

    def screenshot(self, name):
        """Whether it took one. It is saved while Sidekick goes on, as that takes a second."""
        return self.ask(f"screenshot {self.SCREENSHOTS}/{name}") == "ok"

    def fetch_screenshots(self, folder):
        if self.process:
            self.ask("finish")
        self.adb.run("pull", f"{self.SCREENSHOTS}/.", folder, timeout=120)

    def ask(self, request):
        """The answer, or None if the screen reader is broken."""
        while self.process or self.start():
            try:
                self.process.stdin.write(request.encode() + b"\n")
                self.process.stdin.flush()
                answer = self.next_answer(20)
            except OSError:
                answer = None
            if answer:
                return answer
            self.stop()
        return None


class Problem:
    """Something wrong found in the log: a crash, a freeze, or an error the app caught."""

    EXCEPTION = re.compile(r"^(?:Caused by: )?([\w.$]+(?:Exception|Error))\b")
    # caught errors of these types are mistakes in the code, whatever a website answers
    BUGS = {
        "ArithmeticException", "ArrayIndexOutOfBoundsException", "ArrayStoreException",
        "BadParcelableException", "BadTokenException", "ClassCastException",
        "ConcurrentModificationException", "IllegalArgumentException", "IllegalStateException",
        "IndexOutOfBoundsException", "InflateException", "KotlinNullPointerException",
        "MissingBackpressureException", "NegativeArraySizeException", "NoSuchElementException",
        "NotFoundException", "NullPointerException", "OnErrorNotImplementedException",
        "SecurityException", "StringIndexOutOfBoundsException", "SQLiteException",
        "SQLiteConstraintException", "TransactionTooLargeException",
        "UninitializedPropertyAccessException", "UnsupportedOperationException",
        "AbstractMethodError", "ExceptionInInitializerError", "IncompatibleClassChangeError",
        "NoClassDefFoundError", "NoSuchFieldError", "NoSuchMethodError", "NotImplementedError",
        "OutOfMemoryError", "StackOverflowError", "UnsatisfiedLinkError", "VerifyError",
    }

    def __init__(self, kind, line):
        self.kind = kind
        self.lines = [line]
        self.steps = []

    def summary(self):
        if self.kind == "Error notification":
            return "the app showed one"  # the log doesn't have its text
        for line in self.lines:
            if self.EXCEPTION.match(line):
                return line[:200]
        return self.lines[0][:200]

    def is_serious(self):
        return self.kind in ("Crash", "Native crash", "Freeze")

    def is_from_app(self):
        """Whether the app's own code had a part in it."""
        return any(line.startswith(f"\tat {CLASSES}.") for line in self.lines)

    def has_stack(self):
        return any(line.startswith("\tat ") for line in self.lines)

    def fails(self):
        """Whether it is certain enough to be the app's fault."""
        if self.is_serious():
            return True
        # the extractor also trips over websites that answer something unexpected
        if self.kind != "Error" or any(f"\tat {CLASSES}.extractor." in x for x in self.lines):
            return False
        return any(self.is_bug(line) for line in self.lines)

    @classmethod
    def is_bug(cls, line):
        """Whether this line of a stack trace names one of BUGS."""
        name = cls.EXCEPTION.match(line)
        return bool(name) and re.split(r"[.$]", name.group(1))[-1] in cls.BUGS


class LogWatcher(threading.Thread):
    """Reads the log as it is written, keeps it in a file and picks out what matters."""

    LINE = re.compile(r"^\d\d-\d\d \d\d:\d\d:\d\d\.\d+\s+(\d+)\s+\d+ ([VDIWEF]) (.*?)\s*: (.*)$")
    # where the app logs errors that it caught: the page to report one, and those of RxJava
    CAUGHT = (f"class {CLASSES}.error.ErrorActivity", f"class {CLASSES}.App")
    ERROR_NOTIFICATION = "5340681"  # ERROR_REPORT_NOTIFICATION_ID in ErrorUtil.kt
    # Google's design library can't read a color, and lets Android do it. On each video page.
    HARMLESS = ("ResourcesCompat", "Failed to resolve attribute at index")

    def __init__(self, package, path):
        super().__init__(daemon=True)
        self.package = package
        self.path = path
        self.found = []
        self.taken = 0
        self.changed = 0.0  # when a problem, or a line of one, was last found
        self.latest = {}  # (pid, tag): the problem that its next lines belong to
        self.app_pids = set()
        self.explained = set()  # processes that were killed, or whose crash is known
        self.errors = collections.Counter()
        self.focused = True  # whether a window would get what is pressed

    def wait_for_focus(self, seconds=8):
        """Android drops presses while a new window is still opening. Returns whether it opened."""
        end = time.time() + seconds
        while not self.focused and time.time() < end:
            time.sleep(0.05)
        return self.focused

    def run(self):
        process = subprocess.Popen(
            ["adb", "logcat", "-v", "threadtime", "-b", "main,system,crash,events"],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        with open(self.path, "w", encoding="utf-8") as file:
            for raw in process.stdout:
                line = raw.decode("utf-8", "replace").rstrip()
                file.write(line + "\n")
                self.read_line(line)

    def read_line(self, line):
        match = self.LINE.match(line)
        if match:
            self.read(*match.groups())

    def read(self, pid, level, tag, text):
        if tag == "input_focus":
            # it is requested for a window first, and given once the window can be pressed
            self.focused = text.startswith("[Focus entering")
        before = self.latest.get((pid, tag))
        kind = self.kind_of_problem(pid, level, tag, text, before)
        if kind:
            problem = self.latest[pid, tag] = Problem(kind, text)
            self.changed = time.time()
            self.found.append(problem)
        elif before and len(before.lines) < 150:
            self.changed = time.time()
            before.lines.append(text)
        # stack traces are in the log itself, and crashes have their own part of the report
        if level in "EF" and pid in self.app_pids and not text.startswith("\tat ") \
                and tag not in ("AndroidRuntime", "ACRA", "EGL_emulation"):
            self.errors[f"{tag}: {re.sub(r'[0-9a-f]{6,}|[0-9]+', '#', text)[:140]}"] += 1

    def kind_of_problem(self, pid, level, tag, text, before):
        """What kind of problem this line is the start of, or None."""
        package = re.escape(self.package)
        if tag.startswith("am_"):
            fields = text.strip("[]").split(",")
            if tag == "am_proc_start" and len(fields) > 3 \
                    and fields[3].split(":")[0] == self.package:
                self.app_pids.add(fields[1])
                self.explained.discard(fields[1])
            elif tag == "am_kill" and len(fields) > 1:
                self.explained.add(fields[1])
            elif tag == "am_crash":
                self.explained.add(fields[0])
            elif tag == "am_proc_died" and len(fields) > 2 and fields[2] == self.package \
                    and fields[1] not in self.explained:
                return "The app ended by itself"
        elif tag == "AndroidRuntime" and text.startswith("FATAL EXCEPTION"):
            return "Crash"
        elif tag == "ActivityManager" and re.match(rf"ANR in {package}(?![\w.])", text):
            return "Freeze"
        elif tag == "DEBUG" and re.search(rf">>> {package}(?![\w.])", text):
            return "Native crash"
        elif tag == "notification_enqueue" and self.package in text.split(",") \
                and self.ERROR_NOTIFICATION in text.split(","):
            return "Error notification"
        elif level in "EW" and pid in self.app_pids and tag != "ACRA" \
                and re.match(r"^[\w.$]+(Exception|Error)\b", text) \
                and (before is None or before.has_stack()):
            if tag in self.CAUGHT and level == "E":
                return "Error"
            if Problem.is_bug(text) \
                    and not (tag == self.HARMLESS[0] and self.HARMLESS[1] in text):
                return "Logged error"
        return None

    def has_new(self):
        return len(self.found) > self.taken

    def take_new(self):
        """The app's problems since the last call. Waits for the rest of their lines."""
        if not self.has_new():
            return []
        end = time.time() + 2
        while time.time() < end and (time.time() - self.changed < 0.3 or any(
                p.is_serious() for p in self.found[self.taken:])):
            time.sleep(0.05)
        new = self.found[self.taken:]
        self.taken += len(new)
        return [p for p in new if self.is_ours(p)]

    def is_ours(self, problem):
        """Other apps on the emulator can crash too, and Android logs its own errors in ours."""
        if problem.kind == "Crash":
            return any(re.match(rf"Process: {re.escape(self.package)}(?![\w.])", line)
                       for line in problem.lines)
        return problem.kind != "Logged error" or problem.is_from_app()


class Node:
    def __init__(self, element):
        get = element.attrib.get
        self.cls = get("class", "").split(".")[-1]
        self.id = get("resource-id", "").split("/")[-1]
        self.text = get("text", "")
        self.package = get("package", "")
        self.enabled = get("enabled") == "true"
        self.checked = get("checked") == "true"
        self.checkable = get("checkable") == "true"
        self.clickable = get("clickable") == "true"
        self.long_clickable = get("long-clickable") == "true"
        self.scrollable = get("scrollable") == "true"
        numbers = [int(n) for n in re.findall(r"-?\d+", get("bounds", ""))]
        self.left, self.top, self.right, self.bottom = (numbers + [0] * 4)[:4]
        self.children = [Node(child) for child in element]
        if self.cls == "ListView":
            for child in self.children:
                child.clickable = True  # Android doesn't say so, e.g. for choices in a dialog
        self.label = self.text or get("content-desc", "") or next(
            (child.label for child in self.children if child.label), "")

    def walk(self):
        yield self
        for child in self.children:
            yield from child.walk()

    def visible(self):
        return self.right - self.left > 4 and self.bottom - self.top > 4

    def center(self):
        return (self.left + self.right) // 2, (self.top + self.bottom) // 2

    def contains(self, point):
        return self.left <= point[0] < self.right and self.top <= point[1] < self.bottom

    def area(self):
        return (self.right - self.left) * (self.bottom - self.top)


Action = collections.namedtuple("Action", "key kind node")


class Screen:
    # these leave the screen, so they come after everything else on it
    LEAVES = re.compile(r"navigate up|close|cancel|\bback\b|^ok$|^search$", re.IGNORECASE)
    # in the debug settings, to crash on purpose
    NEVER = re.compile(r"crash the (app|player)", re.IGNORECASE)
    # these lead away from the page they are on, so its own buttons come first
    LEAD_AWAY = ("itemRoot", "detail_uploader_root_layout", "uploader_layout")
    # these lie over the rest of the main screen: the menu drawer, and the video page
    COVERS = ("drawer_layout", "fragment_player_holder", "video_item_detail")

    def __init__(self, root, activity, playing=False):
        self.nodes = [n for n in root.walk() if n.visible()]
        self.activity = activity
        self.playing = playing  # whether there is sound
        self.package = next((n.package for n in self.nodes if n.package), "")
        self.dialog = self.dialog_title()
        self.actions = self.find_actions()
        self.signature = hash((activity, frozenset(a.key for a in self.actions)))

    def dialog_title(self):
        """Tells dialogs apart, as their buttons all have the same ids and texts."""
        if not any(n.id in ("button1", "button2", "button3") for n in self.nodes):
            return ""
        title = self.by_id("alertTitle") or next((n for n in self.nodes if n.text), None)
        return title.text[:60] if title else ""

    def page(self):
        """The activity, and which of its pages if they all look the same, as in the settings."""
        toolbar = self.by_id("toolbar")
        if self.activity == "MainActivity" or toolbar is None:
            return self.activity, ""  # its titles come from websites
        return self.activity, next((n.text for n in toolbar.walk() if n.text), "")

    def uncovered(self):
        """The nodes that aren't behind something else, which a tap would hit instead."""
        nodes = self.nodes
        for name in self.COVERS:
            cover = self.by_id(name)
            if cover is None:
                continue
            inside = {id(n) for n in cover.walk()}
            if name == "drawer_layout":
                return [n for n in nodes if id(n) in inside]
            nodes = [n for n in nodes if id(n) in inside or not cover.contains(n.center())]
        return nodes

    def find_actions(self):
        actions = {}
        whole = max((n.area() for n in self.nodes), default=0)
        for node in self.uncovered():
            if not node.enabled or self.NEVER.search(node.label) or node.area() > whole / 2:
                continue
            name = node.label[:60] if node.label or node.id else str(node.center())
            if node.cls == "EditText":
                kinds = ["type"]
                name = ""  # its label is what was typed
            else:
                kinds = ["press"] if node.clickable or node.cls == "SeekBar" else []
                kinds += ["hold"] if node.long_clickable else []
            for kind in kinds:
                key = (kind, self.activity, self.dialog, node.id, name)
                actions.setdefault(key, Action(key, kind, node))
        return sorted(actions.values(), key=lambda a: (
            bool(self.LEAVES.search(a.node.label)) or a.node.id in self.LEAD_AWAY,
            a.kind == "hold", a.node.top, a.node.left))

    def by_id(self, name):
        return next((n for n in self.nodes if n.id == name), None)

    def by_text(self, text):
        return next((n for n in self.nodes if n.text.lower() == text.lower()), None)

    def containing(self, text):
        return next((n for n in self.nodes if text in n.text), None)

    def by_label(self, label):
        return next((n for n in self.nodes if n.clickable and n.label == label), None)

    def row_switch(self, title):
        """The switch in the settings row with this title."""
        rows = [n for n in self.nodes if any(c.text == title for c in n.walk())
                and any(c.checkable for c in n.walk())]
        if not rows:
            return None
        return next(c for c in min(rows, key=Node.area).walk() if c.checkable)


class Rotations:
    """Decides which screens to rotate, as that takes as long as pressing three buttons."""

    def __init__(self):
        self.rotated = {}  # page: the ids of the views that were on it when it was rotated

    def is_new(self, screen):
        """Whether it is a new page, or has at least two views that weren't rotated yet.

        So a dialog with a list of choices is rotated once, and not for each setting.
        """
        ids = {n.id for n in screen.nodes if n.id}
        before = self.rotated.get(screen.page())
        if before is not None and len(ids - before) < 2:
            return False
        self.rotated[screen.page()] = ids | (before or set())
        return True


class Sidekick:
    def __init__(self, adb, package, log, reader, out):
        self.adb = adb
        self.reader = reader
        self.started = time.time()
        self.package = package
        self.log = log
        self.out = out
        self.steps = []
        self.problems = []
        self.checks = []
        self.screens = set()
        self.rotations = Rotations()
        self.known = set()  # problems that are in the steps already
        self.crawled = []  # (part of the app, how it ended, presses)
        self.screenshots = 0
        self.notifications = 0  # how many about errors were opened
        self.presses = 0
        size = re.findall(r"(\d+)x(\d+)", adb.shell("wm", "size"))
        self.width, self.height = (int(n) for n in size[-1])

    # ---- using the device

    def step(self, text):
        self.steps.append(text)
        print(f"{time.strftime('%H:%M:%S')} {text}", flush=True)

    def look(self):
        """What is on the screen now, or None if it can't be read."""
        for _ in range(5):
            if not self.log.wait_for_focus():
                # the emulator sometimes forgets to give it to a window: only opening it again helps
                self.step("No window can be pressed")
                return None
            output = self.reader.read() \
                or self.adb.run("exec-out", "uiautomator", "dump", "/dev/tty", timeout=40)
            match = re.search(r"<hierarchy.*</hierarchy>", output, re.DOTALL)
            if match:
                try:
                    hierarchy = ElementTree.fromstring(
                        re.sub(r"&#(x?0*[0-9a-fA-F]+);", " ", match.group()))
                except ElementTree.ParseError:
                    continue
                if len(hierarchy) == 0 or not self.log.focused:  # between two windows
                    time.sleep(0.3)
                    continue
                root = Node(hierarchy)
                if self.close_error_message(root):
                    continue
                activity = hierarchy.get("activity", "").split(".")[-1]
                return Screen(root, activity or self.activity(),
                              hierarchy.get("playing") == "true")
            # a screen that keeps changing, such as the controls of a playing video
            self.pause_media()
        return None

    def close_error_message(self, root):
        """Closes Android's message that an app froze or crashed, if that is what is shown.

        A slow emulator's own apps can freeze while it starts. The message stays in front of
        everything, and nothing can be read or pressed behind it.
        """
        close = next((n for n in root.walk() if n.id == "aerr_close"), None)
        if close is None:
            return False
        title = next((n.text for n in root.walk() if n.text), "")
        self.step(f"Close Android's message: {title}")
        self.adb.shell("input", "tap", *map(str, close.center()))
        time.sleep(1)
        return True

    def activity(self):
        output = self.adb.shell("dumpsys", "activity", "activities")
        match = re.search(r"ResumedActivity[:=].*?\s([\w.]+)/([\w.$]+)", output)
        return match.group(2).split(".")[-1] if match else "?"

    def tap(self, node, why=None):
        self.step(f"{why or 'Press'} {node.label[:60]!r} ({node.id or node.cls})")
        self.presses += 1
        self.adb.shell("input", "tap", *map(str, node.center()))
        time.sleep(0.3)  # look() waits until the screen is still

    def do(self, action, activity):
        node = action.node
        if action.kind == "press":
            self.tap(node, f"[{activity}] Press")
        elif action.kind == "hold":
            self.step(f"[{activity}] Hold {node.label[:60]!r} ({node.id or node.cls})")
            self.presses += 1
            x, y = map(str, node.center())
            self.adb.shell("input", "swipe", x, y, x, y, "900")
            time.sleep(0.2)
        else:
            self.tap(node, f"[{activity}] Type into")
            self.adb.shell("input", "text", "sidewind")
            self.adb.shell("input", "keyevent", "KEYCODE_ENTER")
            time.sleep(0.3)
            # what is behind the keyboard can't be pressed
            if "mInputShown=true" in self.adb.shell("dumpsys", "input_method"):
                self.back()

    def back(self):
        self.step("Back")
        self.adb.shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(0.3)

    def scroll(self, node=None):
        x = self.width // 2 if node is None else node.center()[0]
        self.step("Scroll")
        top, bottom = (0, self.height) if node is None else (node.top, node.bottom)
        self.adb.shell("input", "swipe", str(x), str(top + (bottom - top) * 3 // 4),
                       str(x), str(top + (bottom - top) // 4), "400")
        time.sleep(0.2)

    def rotate(self):
        """To landscape and back, which makes the app build the screen again, twice."""
        self.step("Rotate to landscape and back")
        for rotation in ("1", "0"):
            self.adb.shell("settings", "put", "system", "user_rotation", rotation)
            time.sleep(1)

    def pause_media(self):
        self.adb.shell("cmd", "media_session", "dispatch", "pause")

    def is_playing(self):
        return bool(re.search(r"state=PlaybackState \{state=(PLAYING|3\b)",
                              self.adb.shell("dumpsys", "media_session")))

    def screenshot(self, name):
        if self.screenshots == MAX_SCREENSHOTS:
            return
        self.screenshots += 1
        name = f"{len(self.steps):04}-{re.sub(r'[^A-Za-z0-9_-]+', '-', name)}.png"
        if not self.reader.screenshot(name):
            self.adb.screenshot(os.path.join(self.out, name))

    # ---- opening parts of the app

    def start(self, activity, *extra):
        self.step(f"Open {activity} {' '.join(extra)}".rstrip())
        self.adb.shell("am", "start", "-W", "-n", f"{self.package}/{CLASSES}.{activity}", *extra)
        time.sleep(0.3)

    def clear_data(self):
        """Back to how the app is right after installing it."""
        self.step("Clear the app's data")
        self.adb.shell("pm", "clear", self.package)
        self.adb.shell("pm", "grant", self.package, "android.permission.POST_NOTIFICATIONS")
        self.adb.shell("appops", "set", self.package, "SYSTEM_ALERT_WINDOW", "allow")

    def reset(self):
        """Clears the data and opens the app, past the start-up notice."""
        self.clear_data()
        self.start("MainActivity")
        # only release builds show the notice, and they do so at once
        main = self.wait(lambda s: s.by_text("Keep Android Open")
                         or s.by_label("Open Drawer"), 20)
        if main and main.by_text("Keep Android Open"):
            self.tap(main.by_id("button1"))

    def open_link(self, url):
        for _ in range(2):
            self.adb.shell("am", "force-stop", self.package)
            self.start("RouterActivity", "-a", "android.intent.action.VIEW", "-d", f"'{url}'")
            # asks what to do with the link, unless there is only one choice
            dialog = self.wait(
                lambda s: s.by_text("Show info") or s.activity == "MainActivity", 15)
            if dialog:
                break
        if dialog and dialog.by_text("Show info"):
            self.tap(dialog.by_text("Show info"))
            once = self.wait(lambda s: s.by_text("Just once"), 5)
            if once:
                self.tap(once.by_text("Just once"))
        time.sleep(1)

    def open_about(self):
        self.start("MainActivity")
        main = self.expect(lambda s: s.by_label("Open Drawer"), "The menu button is there")
        self.tap(main.by_label("Open Drawer"))
        self.expect(lambda s: s.by_id("drawer_layout"), "The menu opens")
        self.tap_text("About & FAQ")

    # ---- guided checks

    def wait(self, condition, seconds):
        """The first screen the condition is true for, or None."""
        end = time.time() + seconds
        while time.time() < end:
            screen = self.look()
            if screen and condition(screen):
                return screen
            time.sleep(0.2)
        return None

    def wait_for_page(self, name, what):
        """The page of a website's video or playlist, once it has the view with this id."""
        page = self.wait(lambda s: s.by_id(name) or s.by_id("error_message_view"), 45)
        if page and page.by_id(name):
            return page
        self.screenshot(f"{what}-not-loaded")
        why = f", the app says: {page.by_id('error_message_view').text}" if page else ""
        raise NotChecked(f"the {what}'s page didn't load{why}")

    def expect(self, condition, what, seconds=10):
        screen = self.wait(condition, seconds)
        if screen is None:
            raise CheckFailed(f"{what}: not so after {seconds} seconds")
        return screen

    def tap_text(self, text):
        for _ in range(8):
            screen = self.wait(lambda s: s.by_text(text), 2)
            if screen:
                self.tap(screen.by_text(text))
                return
            self.scroll()
        raise CheckFailed(f"{text!r} is not on the screen")

    def check(self, name, function, *args, tries=1):
        """Tries again only if a website didn't answer, not if the app did something wrong."""
        result = ("not checked", "")
        while tries and result[0] == "not checked":
            tries -= 1
            self.step(f"== Check: {name}")
            try:
                function(*args)
                result = ("ok", "")
            except NotChecked as e:
                result = ("not checked", str(e))
            except CheckFailed as e:
                result = ("FAILED", str(e))
                self.screenshot(f"failed-{name}")
            self.collect_problems()
            self.step(f"== {result[0]} {result[1]}")
        self.checks.append((name, *result))

    def empty(self, field, what):
        """Waits for the text field with this id, which has the focus, and empties it."""
        before = self.expect(lambda s: s.by_id(field), what).by_id(field).text
        self.adb.shell("input", "keycombination", "KEYCODE_CTRL_LEFT", "KEYCODE_A")
        self.adb.shell("input", "keyevent", "KEYCODE_DEL")
        left = self.expect(lambda s: s.by_id(field), what).by_id(field).text
        if left and before.startswith(left):  # not all of it was selected; takes seconds
            self.adb.shell("input", "keyevent", "KEYCODE_MOVE_END")
            self.adb.shell("input", "keyevent", *["KEYCODE_DEL"] * len(left))

    def set_server(self, address):
        self.tap_text("SponsorBlock server")
        self.empty("api_url_edit", "The server dialog opens")
        if address:
            self.step(f"Type {address}")
            self.adb.shell("input", "text", f"'{address}'")
        # looked up only now, as the keyboard moves it
        dialog = self.expect(lambda s: s.by_id("button1"), "The server dialog has an OK button")
        self.tap(dialog.by_id("button1"))

    def check_sponsorblock_settings(self):
        self.start("settings.SettingsActivity")
        self.tap_text("SponsorBlock")

        self.set_server("http://example.org/api/")
        dialog = self.expect(lambda s: s.by_id("api_url_edit"),
                             "The dialog stays open for an address without https")
        self.tap(dialog.by_id("button2"))

        self.set_server("")
        self.expect(lambda s: s.by_text("No server set, so SponsorBlock is off"),
                    "Without a server, the settings say that SponsorBlock is off")
        self.expect(lambda s: s.by_text("Skip sponsors")
                    and not s.by_text("Skip sponsors").enabled,
                    "Without a server, 'Skip sponsors' can't be switched on")

        for _ in range(3):
            self.tap_text("SponsorBlock server")
            dialog = self.expect(lambda s: s.by_id("icon_api_url_help"), "The server dialog opens")
            self.tap(dialog.by_id("icon_api_url_help"))
            # on a slow emulator the keyboard can move the dialog just before the press, which
            # then lands beside it and closes it
            if self.wait(lambda s: s.by_text("Use official server"), 5):
                break
        self.tap_text("Use official server")
        dialog = self.expect(lambda s: s.by_id("api_url_edit"), "Back in the server dialog")
        self.tap(dialog.by_id("button1"))
        self.expect(lambda s: s.by_text("https://sponsor.ajay.app/api/"),
                    "The official server is set")

        self.tap_text("Skip sponsors")
        self.expect(lambda s: s.row_switch("Skip sponsors")
                    and s.row_switch("Skip sponsors").checked, "'Skip sponsors' is switched on")
        self.screenshot("sponsorblock-settings")

        self.tap_text("Categories")
        self.expect(lambda s: s.by_text("Sponsor"), "The categories open")
        self.screenshot("sponsorblock-categories")

        # once crashed the app
        self.tap_text("Seek bar color")
        self.empty("edit", "The color dialog opens")
        # looked up only now, as the keyboard moves it
        dialog = self.expect(lambda s: s.by_id("button1"), "The color dialog has an OK button")
        self.tap(dialog.by_id("button1"))
        self.expect(lambda s: s.by_text("Seek bar color") and not s.by_id("edit"),
                    "An empty color is refused, and the categories are still there")

    def show_controls(self):
        """Shows the player's controls, with the second row of buttons."""
        for _ in range(4):
            screen = self.look()
            if screen and screen.by_id("sleepTimerButton"):
                return screen
            if screen and screen.by_id("moreOptionsButton"):
                self.tap(screen.by_id("moreOptionsButton"))
            else:
                self.step("Tap the video")
                self.adb.shell("input", "tap", str(self.width // 3), str(self.height // 7))
                time.sleep(1)
        raise CheckFailed("The sleep timer button is not in the player's controls")

    def check_player(self, url, sponsorblock):
        self.open_link(url)
        page = self.wait_for_page("detail_controls_background", "video")
        if not self.is_playing():
            play = page.by_id("detail_thumbnail_root_layout")
            if play:
                self.tap(play)
        for _ in range(30):
            if self.is_playing():
                break
            time.sleep(1)
        else:
            self.screenshot("video-not-playing")
            raise NotChecked("the video didn't start playing")
        time.sleep(5)
        self.pause_media()
        time.sleep(1)
        if self.is_playing():
            raise CheckFailed("The video doesn't pause")

        controls = self.show_controls()
        self.screenshot("player-controls")
        if sponsorblock and not controls.by_id("switchSponsorBlocking"):
            raise CheckFailed("The SponsorBlock button is not in the player's controls")

        self.tap(controls.by_id("sleepTimerButton"))
        menu = self.expect(lambda s: s.by_text("End of the current video"), "The timer menu opens")
        self.screenshot("sleep-timer-menu")
        self.tap(menu.by_text("End of the current video"))
        self.tap(self.show_controls().by_id("sleepTimerButton"))
        menu = self.expect(lambda s: s.by_text("Turn off"), "A running timer can be turned off")
        self.tap(menu.by_text("Turn off"))
        self.tap(self.show_controls().by_id("sleepTimerButton"))
        menu = self.expect(lambda s: s.by_text("End of the current video"), "The menu opens again")
        if menu.by_text("Turn off"):
            raise CheckFailed("The timer is still on after turning it off")
        self.back()

    def check_playlist(self):
        self.open_link(YOUTUBE_PLAYLIST)
        self.wait_for_page("uploader_layout", "playlist")

        def button_says(text):
            return lambda s: s.by_id("follow_playlist_button") \
                and s.by_id("follow_playlist_button").text.lower() == text

        page = self.expect(button_says("subscribe to playlist"), "The page has the button")
        self.screenshot("playlist-button")
        self.tap(page.by_id("follow_playlist_button"))
        page = self.wait(lambda s: button_says("subscribed to playlist")(s)
                         or s.by_id("snackbar_text"), 60)
        if page and page.by_id("snackbar_text"):
            self.screenshot("playlist-error")
            raise NotChecked(f"an error was shown: {page.by_id('snackbar_text').text}")
        if page is None:
            raise CheckFailed("The button doesn't say that the playlist is subscribed to")
        self.screenshot("playlist-subscribed")

        # it is the channel's only one, so the app has to ask first
        self.tap(page.by_id("follow_playlist_button"))
        dialog = self.expect(lambda s: s.by_text("Unsubscribe from this playlist?"),
                             "The app asks what to do with the channel's last playlist")
        self.screenshot("playlist-last")
        self.tap(dialog.by_id("button1"))
        self.expect(button_says("subscribe to playlist"), "The playlist is unsubscribed from")

    def check_trending_pages(self):
        def open_menu():
            main = self.expect(lambda s: s.by_label("Open Drawer"), "The menu button is there")
            self.tap(main.by_label("Open Drawer"))

        def trending(screen):
            names = ("Trending music", "Gaming trends", "Trending podcasts",
                     "Trending movies and shows")
            return next((n for n in screen.nodes if n.text in names), None)

        def any_trending(screen):
            # "Live" is also the main page's title, behind the menu
            return trending(screen) or any(n.label == "Live" for n in screen.nodes)

        open_menu()
        menu = self.expect(lambda s: s.by_text("Settings") and trending(s),
                           "The menu has YouTube's trending pages")
        # with a page on top, the app has to build the main page again when going back to it
        self.tap(trending(menu))
        self.expect(lambda s: not s.by_text("Settings"), "The trending page opens")

        self.start("settings.SettingsActivity")
        self.tap_text("Content")
        self.tap_text("Hide trending pages")
        self.expect(lambda s: s.row_switch("Hide trending pages")
                    and s.row_switch("Hide trending pages").checked,
                    "'Hide trending pages' is switched on")
        self.screenshot("trending-pages-setting")

        # not by opening the app anew, to check that it notices the change by itself
        self.back()
        self.back()
        self.expect(lambda s: s.activity == "MainActivity", "The trending page is still open")
        self.back()
        self.expect(lambda s: s.by_label("Subscriptions") and s.by_id("refresh_root_view")
                    and not any_trending(s),
                    "The main page starts with the feed instead of the trending tab")
        self.screenshot("trending-pages-main-page")
        open_menu()
        self.expect(lambda s: s.by_text("Subscriptions") and s.by_text("Settings")
                    and not any_trending(s),
                    "The trending pages are gone from the menu, and the other pages are not")
        self.screenshot("trending-pages-hidden")

    # ---- pressing everything

    def crawl(self, name, open_area, avoid, seconds):
        """Avoids the activities that are another part's to crawl."""
        self.step(f"== Crawl: {name}, for up to {seconds:.0f} seconds")
        end = time.time() + seconds
        pressed = set()
        per_id = collections.Counter()
        seen = set()  # signatures
        opened_by = {}  # signature: the button that first led there
        missed = {}  # button: what is still to press on the screen it opens
        reopened = collections.Counter()
        scrolls = collections.Counter()
        waits = collections.Counter()
        last = None  # (signature, key, what was left to press there)
        outside = unread = 0
        tried, tried_before = 0, -1
        scrolled = None  # the signature of the screen that was just scrolled
        ended = "finished"
        idle_scrolls = 0  # since something was last pressed
        crashes = 0
        paused = 0.0

        def open_again():
            try:
                open_area()
            except CheckFailed as e:
                self.step(f"Could not open it: {e}")

        open_again()

        def group(action):
            """What counts together for the limits in done()."""
            if action.node.label.lower() == "cancel":
                return action.kind, action.key[1], "cancel"  # in any dialog
            return action.key[:4]

        def done(action):
            # one row of a list, or choice in a dialog, is much like the next
            # the rows of the settings have no ids, but each does something else
            limit = {"itemRoot": 3, "text1": 1}.get(
                action.node.id, 40 if action.key[1] == "MainActivity" else 300)
            if group(action) != action.key[:4]:
                limit = 3
            if per_id[group(action)] >= limit:
                return True
            return action.key in pressed and not missed.get(action.key, set()) - pressed

        while time.time() < end:
            if self.collect_problems():
                last = None
                crashes += 1
                if crashes == 4:
                    ended = "kept crashing"
                    break
                open_again()
                continue
            screen = self.look()
            if screen is None or screen.package != self.package or screen.activity in avoid:
                last = None
                outside += screen is not None
                unread += screen is None
                if screen and "launcher" in screen.package:
                    if self.log.has_new():
                        continue  # it crashed
                    if outside == 1:
                        time.sleep(0.5)  # it can also show for a moment while the app opens
                        continue
                    outside = 3  # the app was left, and pressing back doesn't return to it
                if outside <= 2 and unread <= 2:
                    self.back()
                    continue
                outside = unread = 0
                if tried == tried_before:
                    break  # nothing new was found since it was last opened
                tried_before = tried
                open_again()
                continue
            outside = unread = 0
            self.saw(screen, name)
            if screen.playing and time.time() - paused > 3:
                # a playing video keeps the emulator so busy that a press takes ten seconds
                self.step("Pause what is playing")
                self.pause_media()
                paused = time.time()

            if last and last[0] != screen.signature:
                if last[1] and screen.signature not in seen:  # else it only led back
                    opened_by[screen.signature] = last[1]
                # e.g. a dialog that closed at the first button: open it again for the others
                opener = opened_by.get(last[0])
                here = {a.key for a in screen.actions}
                if last[2] - here and opener and reopened[opener] < 2:
                    reopened[opener] += 1
                    missed[opener] = last[2]
            last = None
            seen.add(screen.signature)
            if scrolled == screen.signature:
                scrolls[scrolled] = 2  # that was the end of the list
            scrolled = None

            # a message at the bottom would be gone after it
            if screen.activity != "ErrorActivity" and not screen.by_id("snackbar_action") \
                    and self.rotations.is_new(screen):
                self.rotate()
                last = (screen.signature, None, {a.key for a in screen.actions})
                continue

            # the app shows an error it caught for a few seconds only, and logs it when pressed
            todo = [a for a in screen.actions if a.node.id == "snackbar_action"
                    and a.node.text.lower() == "report" and per_id[a.key[:4]] < 5]
            todo += sorted((a for a in screen.actions if not done(a) and a not in todo),
                           key=lambda a: a.node.label.lower() not in OWN_FEATURES)
            lists = [n for n in screen.nodes if n.scrollable]
            if todo:
                action = todo[0]
                tried += 1
                idle_scrolls = 0
                pressed.add(action.key)
                missed.pop(action.key, None)
                per_id[group(action)] += 1
                last = (screen.signature, action.key, {a.key for a in todo[1:] if not done(a)})
                self.do(action, screen.activity)
            elif waits[screen.signature] < (10 if screen.by_id("loading_progress_bar")
                                            else screen.activity == "MainActivity"):
                waits[screen.signature] += 1  # more may still be loading from a website
                time.sleep(1)
            elif lists and scrolls[screen.signature] < 2 and idle_scrolls < 6:
                idle_scrolls += 1
                scrolls[screen.signature] += 1
                scrolled = screen.signature
                self.scroll(max(lists, key=Node.area))
            else:
                idle_scrolls = 0
                self.back()
        else:
            ended = "not finished in time"
        self.step(f"== {name}: {ended}, {tried} presses")
        self.crawled.append((name, ended, tried))
        time.sleep(1)  # for a crash right after the last press
        self.collect_problems()

    def saw(self, screen, area):
        if screen.signature in self.screens:
            return
        self.screens.add(screen.signature)
        self.screenshot(f"{area}-{screen.activity}")

    def collect_problems(self):
        """Notes the new problems. Returns whether the app has to be opened again."""
        stopped = notified = False
        for problem in self.log.take_new():
            notified = notified or problem.kind == "Error notification"
            problem.steps = self.steps[-12:]
            if problem.kind == "Freeze":
                problem.lines += self.frozen_at()
            self.problems.append(problem)
            stopped = stopped or problem.is_serious()
            text = f"{problem.kind}: {problem.summary()}"
            if text in self.known and not problem.is_serious():
                continue  # the report says how often it happened
            self.known.add(text)
            self.step(f"!! {text}")
            if problem.kind != "Logged error":
                self.screenshot(problem.kind)
        if stopped:
            self.adb.shell("am", "force-stop", self.package)
        elif notified and self.notifications < 3:
            self.notifications += 1
            self.open_error_notification()
            return self.collect_problems()
        return stopped

    def open_error_notification(self):
        """The app logs the error of a notification only once that is pressed."""
        self.step("Look at the error notification")
        self.adb.shell("cmd", "statusbar", "expand-notifications")
        time.sleep(0.5)
        title = "encountered an error, tap to report"
        shade = self.wait(lambda s: s.containing(title), 5)
        if shade is None:
            self.adb.shell("cmd", "statusbar", "collapse")
            return
        self.tap(shade.containing(title))
        if self.wait(lambda s: s.activity == "ErrorActivity", 5):
            self.screenshot("error-of-notification")
            self.back()

    def frozen_at(self):
        """What the main thread was doing in the latest freeze."""
        name = self.adb.shell("ls -t /data/anr | head -n 1").strip()
        traces = self.adb.shell("cat", f"/data/anr/{name}")
        main = re.search(r'^"main".*?(?=\n\s*\n|\Z)', traces, re.DOTALL | re.MULTILINE)
        return ["", *main.group().splitlines()[:40]] if main else []

    def random_events(self):
        self.step(f"== {RANDOM_EVENTS} random events")
        output = self.adb.shell(
            "monkey", "-v", "-v", "-p", self.package, "-s", "1", "--throttle", "75",
            "--pct-syskeys", "0", "--pct-anyevent", "0", "--pct-flip", "0", "--pct-rotation", "3",
            "--ignore-crashes", "--ignore-timeouts", "--ignore-security-exceptions",
            str(RANDOM_EVENTS), timeout=420)
        with open(os.path.join(self.out, "random-events.txt"), "w", encoding="utf-8") as file:
            file.write(output)
        self.collect_problems()
        injected = re.search(r"Events injected: (\d+)", output)
        done = injected is not None and int(injected.group(1)) >= RANDOM_EVENTS
        self.checks.append((
            f"{RANDOM_EVENTS} random taps, swipes and rotations", "ok" if done else "not checked",
            "" if done else f"stopped at {injected.group(1) if injected else 'an unknown number'}"))

    # ---- everything together

    def guided_checks(self):
        self.reset()
        self.check("SponsorBlock settings", self.check_sponsorblock_settings)
        self.check("Player, with a YouTube video", self.check_player, YOUTUBE_VIDEO, True)
        self.check("Player, with a media.ccc.de video", self.check_player, CCC_VIDEO, False,
                   tries=2)
        self.check("Subscribing to a playlist", self.check_playlist)
        self.reset()  # the playlist's page is still open
        self.check("Hiding the trending pages", self.check_trending_pages)

    def work(self, parts, minutes):
        if "checks" in parts:
            self.guided_checks()

        def activity(name):
            return lambda: self.start(name)

        def link(url):
            return lambda: self.open_link(url)

        main = ("MainActivity",)
        others = ("SettingsActivity", "DownloadActivity")
        # each gets the time that those before it didn't need, so the ones that there is
        # always more to press in come last
        areas = [
            ("downloads", activity("download.DownloadActivity"), main, 0.5),
            ("about", self.open_about, main, 1),
            ("settings", activity("settings.SettingsActivity"), main, 6),
            ("main", activity("MainActivity"), others, 4),
            ("youtube-video", link(YOUTUBE_VIDEO), others, 0.5),
            ("youtube-channel", link(YOUTUBE_CHANNEL), others, 1),
            ("youtube-playlist", link(YOUTUBE_PLAYLIST), others, 1),
            ("video", link(CCC_VIDEO), others, 2),
        ]
        areas = [area for area in areas if area[0] in parts]
        seconds = minutes * 60
        for i, (name, open_area, avoid, weight) in enumerate(areas):
            if name in ("main", "about"):
                self.reset()
            else:
                self.clear_data()  # these open something else than the main page
            started = time.time()
            self.crawl(name, open_area, avoid,
                       seconds * weight / sum(area[-1] for area in areas[i:]))
            seconds = max(0, seconds - (time.time() - started))
        if "random" in parts:
            self.reset()
            self.random_events()

    def failures(self):
        # the app also logs a crash as an error, when it shows the page to report it
        crashes = {p.summary() for p in self.problems if p.kind == "Crash"}
        counts = collections.Counter(
            f"{p.kind}: {p.summary()}" for p in self.problems
            if p.fails() and not (p.kind == "Error" and p.summary() in crashes))
        failures = [f"{text} ({n} times)" if n > 1 else text for text, n in counts.items()]
        failures += [f"Check failed: {n}: {why}" for n, result, why in self.checks
                     if result == "FAILED"]
        # the others depend on a website
        failures += [f"Nothing could be pressed in this part of the app: {name}"
                     for name, _, presses in self.crawled
                     if not presses and name in ("settings", "main", "downloads", "about")]
        if not self.log.is_alive():
            failures.append("Reading the log stopped, so crashes after that were not noticed")
        if self.reader.broken:
            failures.append("Sidekick's screen reader didn't work, so it was slow and pressed "
                            f"fewer buttons: {self.reader.broken}")
        if self.presses < MIN_PRESSES:
            failures.append(f"Only {self.presses} buttons pressed: Sidekick couldn't use the app")
        return failures

    def report(self, parts, stopped):
        failures = self.failures() + ([f"Sidekick itself broke: {stopped}"] if stopped else [])
        lines = [f"## Sidekick: {', '.join(parts)}", ""]
        lines += [f"- ❌ {f}" for f in failures] or ["✅ No crashes, freezes or bugs."]
        skipped = [name for name, result, _ in self.checks if result == "not checked"]
        if skipped:
            lines += ["", f"⚠️ Not checked this time: {'; '.join(skipped)}."]
        minutes = (time.time() - self.started) / 60
        lines += ["", f"{self.presses} presses on {len(self.screens)} different screens in "
                  f"{minutes:.1f} minutes. Screenshots, steps and the whole log are in the run's "
                  "`sidekick` artifacts."]
        lines += ["",
                  "| Check | Result | Why |", "| --- | --- | --- |"]
        lines += [f"| {name} | {result} | {why} |" for name, result, why in self.checks]
        lines += [f"| Pressing everything: {name} | {ended} | {presses} presses |"
                  for name, ended, presses in self.crawled]
        # the first of each, with the most serious kind if there are several
        first = {}
        times = collections.Counter(p.summary() for p in self.problems)
        for problem in sorted(self.problems, key=lambda p: (not p.fails(), p.kind == "Error")):
            first.setdefault(problem.summary(), problem)
        for problem in first.values():
            if problem.fails():
                lines += ["", f"### {problem.kind}", "", "Last steps before it:", "", "```",
                          *problem.steps, "```", "", "```", *problem.lines[:100], "```"]
        others = [p for p in first.values() if not p.fails()]
        if others:
            lines += ["", "### Worth a look", "",
                      "Not failures by themselves: a website that refuses the request, or a button "
                      "that restarts the app, leads here too. A logged error is one that the app "
                      "wrote to its log without showing it.", "", "```"]
            for problem in others:
                n = times[problem.summary()]
                often = f" ({n} times)" if n > 1 else ""
                lines += [f"{problem.kind}: {problem.summary()}{often}",
                          f"    after: {problem.steps[-1] if problem.steps else '?'}"]
            lines += ["```"]
        if self.log.errors:
            lines += ["", "### Most common errors in the app's log", "", "```",
                      *(f"{n:5} x {text}" for text, n in self.log.errors.most_common(15)), "```"]
        return "\n".join(lines) + "\n", bool(failures)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("apk")
    parser.add_argument("--parts", nargs="+", choices=PARTS, default=PARTS)
    parser.add_argument("--minutes", type=float, default=15, help="how long to crawl for")
    parser.add_argument("--out", default="sidekick")
    options = parser.parse_args()
    os.makedirs(options.out, exist_ok=True)

    adb = Adb()
    # as root, screens that other apps can't open can be opened directly
    adb.run("root")
    adb.run("wait-for-device")
    before = set(adb.shell("pm", "list", "packages").split())
    print(adb.run("install", "-r", options.apk, timeout=180))
    added = set(adb.shell("pm", "list", "packages").split()) - before
    if len(added) != 1:
        sys.exit(f"Expected one new app after installing, but got {added or 'none'}")
    package = added.pop().removeprefix("package:")
    adb.shell("settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
    # crashes and freezes are found in the log, and a message about one covers everything
    adb.shell("settings", "put", "global", "hide_error_dialogs", "1")
    # rotated only when Sidekick says so
    adb.shell("settings", "put", "system", "accelerometer_rotation", "0")
    adb.shell("settings", "put", "system", "user_rotation", "0")
    reader = ScreenReader(adb, options.out)
    reader.install()
    adb.run("logcat", "-b", "all", "-G", "16M")
    adb.run("logcat", "-b", "all", "-c")

    log = LogWatcher(package, os.path.join(options.out, "logcat.txt"))
    log.start()
    sidekick = Sidekick(adb, package, log, reader, options.out)
    stopped = None
    try:
        sidekick.work(options.parts, options.minutes)
    except Exception as e:  # the report is worth having in any case
        traceback.print_exc()
        stopped = repr(e)
    reader.fetch_screenshots(options.out)

    text, failed = sidekick.report(options.parts, stopped)
    for path, mode, content in [
            (os.path.join(options.out, "report.md"), "w", text),
            (os.path.join(options.out, "steps.txt"), "w", "\n".join(sidekick.steps) + "\n"),
            (os.environ.get("GITHUB_STEP_SUMMARY"), "a", text)]:
        if path:
            with open(path, mode, encoding="utf-8") as file:
                file.write(content)
    print(text)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
