"""Tests how Sidekick reads the log and finds its way. CI runs them before it builds the app."""

import contextlib
import io
import tempfile
import unittest
import xml.etree.ElementTree as ElementTree
from unittest import mock

from sidekick import LogWatcher, Node, Rotations, Screen, ScreenReader, Sidekick

PACKAGE = "io.github.sidewindproject.continuous.test"
ERROR_PAGE = "class org.schabi.newpipe.error.ErrorActivity"


def problems(*lines):
    log = LogWatcher(PACKAGE, "")
    log.read_line(line("am_proc_start", f"[0,500,10190,{PACKAGE},activity,x]", pid=1, level="I"))
    for text in lines:
        log.read_line(text)
    return log.found


def line(tag, text, pid=500, level="E"):
    return f"12-23 05:17:56.499 {pid:5} {pid:5} {level} {tag}: {text}"


class LogTest(unittest.TestCase):
    def only(self, *lines):
        found = problems(*lines)
        self.assertEqual(1, len(found), [p.kind for p in found])
        return found[0]

    def test_crash_keeps_its_lines_when_others_come_between(self):
        crash = self.only(
            line("AndroidRuntime", "FATAL EXCEPTION: main"),
            line("chromium", "something else"),
            line("AndroidRuntime", f"Process: {PACKAGE}, PID: 500"),
            line("AndroidRuntime", "java.lang.IllegalStateException: no"))
        self.assertEqual("Crash", crash.kind)
        self.assertEqual("java.lang.IllegalStateException: no", crash.summary())
        self.assertTrue(crash.fails())

    def test_freeze_of_this_app_only(self):
        self.assertTrue(self.only(
            line("ActivityManager", f"ANR in {PACKAGE} ({PACKAGE}/.MainActivity)", 1)).fails())
        self.assertEqual([], problems(line("ActivityManager", f"ANR in {PACKAGE}.other", 1)))

    def test_caught_bug_fails(self):
        self.assertTrue(self.only(
            line(ERROR_PAGE, "java.lang.NullPointerException: null"),
            line(ERROR_PAGE, "\tat org.schabi.newpipe.local.feed.FeedFragment.a(x:1)")).fails())

    def test_caught_bug_as_a_cause_fails(self):
        self.assertTrue(self.only(
            line(ERROR_PAGE, "java.lang.RuntimeException: wrapped"),
            line(ERROR_PAGE, "\tat org.schabi.newpipe.App.a(x:1)"),
            line(ERROR_PAGE, "Caused by: java.lang.ClassCastException: no")).fails())

    def test_undeliverable_bug_fails(self):
        tag = "class org.schabi.newpipe.App"
        self.assertTrue(self.only(
            line(tag, "RxJavaPlugin: Undeliverable Exception received: "),
            line(tag, "java.lang.IndexOutOfBoundsException: 3"),
            line(tag, "\tat org.schabi.newpipe.App.a(x:1)")).fails())

    def test_error_a_website_can_cause_does_not_fail(self):
        for error in ("org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException: no",
                      "java.lang.NullPointerException: null", "java.io.IOException: no"):
            with self.subTest(error):
                self.assertFalse(self.only(
                    line(ERROR_PAGE, error),
                    line(ERROR_PAGE, "\tat org.schabi.newpipe.DownloaderImpl.execute(x:38)"),
                    line(ERROR_PAGE, "\tat org.schabi.newpipe.extractor.ListExtractor.b(x:2)"))
                    .fails())

    def test_bug_that_is_only_logged_is_listed_without_failing(self):
        logged = self.only(
            line("StateSaver", "Failed to restore state"),
            line("StateSaver", "java.lang.NullPointerException: null"),
            line("StateSaver", "\tat org.schabi.newpipe.util.StateSaver.tryToRestore(x:66)"))
        self.assertEqual("Logged error", logged.kind)
        self.assertFalse(logged.fails())
        self.assertEqual([], problems(line("OkHttp", "java.io.IOException: no")))

    def test_only_errors_with_the_apps_code_in_them_are_taken(self):
        for frame, count in (("org.schabi.newpipe.util.StateSaver.a(x:1)", 1),
                             ("android.view.ViewRootImpl$W.showInsets(x:1)", 0)):
            with self.subTest(frame):
                log = LogWatcher(PACKAGE, "")
                log.app_pids.add("500")
                log.read_line(line("Binder", "java.lang.NullPointerException: no", level="W"))
                log.read_line(line("Binder", f"\tat {frame}", level="W"))
                self.assertEqual(count, len(log.take_new()))
                self.assertFalse(log.has_new())

    def test_color_that_a_library_can_not_read_is_ignored(self):
        self.assertEqual([], problems(
            line("ResourcesCompat", "java.lang.UnsupportedOperationException: "
                 "Failed to resolve attribute at index 0: TypedValue{t=0x2}", level="W"),
            line("ResourcesCompat", "\tat org.schabi.newpipe.MainActivity.a(x:1)", level="W")))

    def test_focus_is_there_once_a_window_has_it(self):
        log = LogWatcher(PACKAGE, "")
        for text, focused in (
                ("[Requesting to set focus to null window,reason=UpdateInputWindows]", False),
                (f"[Focus request 3c6b640 {PACKAGE}/x,reason=UpdateInputWindows]", False),
                (f"[Focus entering 3c6b640 {PACKAGE}/x (server),reason=setFocusedWindow]", True),
                (f"[Focus leaving 3c6b640 {PACKAGE}/x (server),reason=NO_WINDOW]", False)):
            log.read_line(line("input_focus", text, 1, "I"))
            self.assertEqual(focused, log.focused, text)

    def test_two_errors_are_kept_apart(self):
        stack = line(ERROR_PAGE, "\tat a.b(x:1)")
        self.assertEqual(2, len(problems(
            line(ERROR_PAGE, "java.io.IOException: one"), stack,
            line(ERROR_PAGE, "java.io.IOException: two"), stack)))

    def test_app_that_ends_by_itself(self):
        died = line("am_proc_died", f"[0,500,{PACKAGE},0,2]", 1, "I")
        self.assertFalse(self.only(died).fails())
        killed = line("am_kill", f"[0,500,{PACKAGE},0,stop {PACKAGE} due to clear data,1]", 1, "I")
        self.assertEqual([], problems(killed, died))
        crashed = line("am_crash", f"[500,0,{PACKAGE},1,java.lang.X,no,a,1]", 1, "I")
        self.assertEqual([], problems(crashed, died))


class RotationsTest(unittest.TestCase):
    @staticmethod
    def screen(activity, *ids, title=None):
        root = ElementTree.Element("node", bounds="[0,0][100,100]")
        for name in ids:
            ElementTree.SubElement(root, "node", {"resource-id": f"x:id/{name}",
                                                  "bounds": "[0,0][50,50]"})
        if title:
            toolbar = ElementTree.SubElement(root, "node", {"resource-id": "x:id/toolbar",
                                                            "bounds": "[0,0][50,50]"})
            ElementTree.SubElement(toolbar, "node", text=title, bounds="[0,0][50,50]")
        return Screen(Node(root), activity)

    def test_each_page_of_the_settings_but_not_each_list_of_choices(self):
        rotations = Rotations()
        for new, ids, title in ((True, ("recycler_view",), "Download"),
                                (True, ("recycler_view",), "Appearance"),
                                (False, ("recycler_view",), "Download"),
                                (True, ("alertTitle", "text1", "button2"), None),
                                (False, ("alertTitle", "text1", "button2"), None),
                                (True, ("alertTitle", "api_url_edit", "icon_api_url_help"), None)):
            with self.subTest(ids=ids, title=title):
                self.assertEqual(new, rotations.is_new(
                    self.screen("SettingsActivity", *ids, title=title)))

    def test_titles_from_websites_do_not_count(self):
        rotations = Rotations()
        self.assertTrue(rotations.is_new(self.screen("MainActivity", "a", "b", title="One")))
        self.assertFalse(rotations.is_new(self.screen("MainActivity", "a", "b", title="Two")))


class FakeClock:
    """Makes sleeping take no time."""

    def __init__(self):
        self.now = 1000.0

    def time(self):
        self.now += 0.01  # so that waiting for something always ends
        return self.now

    def sleep(self, seconds):
        self.now += seconds

    @staticmethod
    def strftime(_):
        return ""


class FakePhone:
    """An app with pages of buttons, in place of both the emulator and the screen reader.

    A page is a title, or "" for a dialog, and its buttons: a text, an id, and the page it opens,
    "back", None if nothing happens, or a function.
    """

    broken = ""

    def __init__(self, pages, opens=True):
        self.pages = pages
        self.opens = opens
        self.shown = []  # the page in front is last; none is the home screen
        self.pressed = []

    def run(self, *_, **__):
        return ""

    def screenshot(self, _):
        return True

    def shell(self, *args, **_):
        if args[:2] == ("wm", "size"):
            return "Physical size: 1000x2000"
        if args[:2] == ("am", "start") and self.opens:
            self.shown = ["start"]
        elif args[:2] == ("input", "keyevent") and args[2] == "KEYCODE_BACK":
            self.shown = self.shown[:-1]
        elif args[:2] == ("input", "tap") and self.shown:
            row = int(args[3]) // 100 - 1
            buttons = self.pages[self.shown[-1]][1]
            if 0 <= row < len(buttons):
                self.press(*buttons[row])
        return ""

    def press(self, text, _, target):
        self.pressed.append(text)
        if callable(target):
            target()
        elif target == "back":
            self.shown.pop()
        elif target:
            self.shown.append(target)

    def read(self):
        root = ElementTree.Element("hierarchy", activity="x.SettingsActivity")
        package = PACKAGE if self.shown else "com.android.launcher3"
        window = ElementTree.SubElement(
            root, "node", package=package, bounds="[0,0][1000,2000]")
        if self.shown:
            title, buttons = self.pages[self.shown[-1]]
            bar = ElementTree.SubElement(window, "node", {
                "resource-id": "x:id/toolbar" if title else "x:id/alertTitle",
                "text": "" if title else self.shown[-1], "bounds": "[0,0][1000,90]"})
            ElementTree.SubElement(bar, "node", text=title, bounds="[0,0][500,90]")
            for i, (text, name, _) in enumerate(buttons, 1):
                ElementTree.SubElement(window, "node", {
                    "text": text, "resource-id": f"x:id/{name}" if name else "",
                    "clickable": "true", "enabled": "true",
                    "bounds": f"[0,{i * 100}][900,{i * 100 + 90}]"})
        return ElementTree.tostring(root, encoding="unicode")


class CrawlTest(unittest.TestCase):
    def crawl(self, pages, seconds=1000, opens=True):
        self.log = LogWatcher(PACKAGE, "")
        self.log.app_pids.add("500")
        self.phone = FakePhone(pages, opens)
        with tempfile.TemporaryDirectory() as out, \
                mock.patch("sidekick.time", FakeClock()), \
                contextlib.redirect_stdout(io.StringIO()):
            sidekick = Sidekick(self.phone, PACKAGE, self.log, self.phone, out)
            sidekick.crawl("settings", lambda: sidekick.start("settings.SettingsActivity"),
                           ("MainActivity",), seconds)
            self.report, self.failed = sidekick.report(["settings"], None)
        return sidekick

    @staticmethod
    def settings(count):
        """A page that opens this many dialogs, which each close when a choice is made."""
        dialogs = {f"Setting {i}": ("", [("One", "text1", "back"), ("Two", "text1", "back"),
                                         ("Cancel", "button2", "back")]) for i in range(count)}
        return {"start": ("Settings", [("Appearance", "", "page"), ("About", "", None)]),
                "page": ("Appearance", [(name, "", name) for name in dialogs]), **dialogs}

    def test_everything_is_pressed_without_repeating_much(self):
        sidekick = self.crawl(self.settings(8))
        pressed = self.phone.pressed
        for name in ("Appearance", "About", *(f"Setting {i}" for i in range(8))):
            self.assertIn(name, pressed)
        self.assertEqual(8, pressed.count("One"))
        self.assertEqual(0, pressed.count("Two"))  # much like the other choice
        self.assertLessEqual(pressed.count("Cancel"), 3)
        self.assertLessEqual(len(pressed), 2 + 8 * 2 + 3 * 2 + 2)
        self.assertEqual([("settings", "finished", len(pressed))], sidekick.crawled)

    def test_report_says_when_there_was_too_little_time(self):
        self.crawl(self.settings(8), seconds=5)
        self.assertIn("| Pressing everything: settings | not finished in time |", self.report)

    def test_crash_is_found_and_the_rest_is_still_pressed(self):
        def crash():
            self.phone.shown = []
            for text in ("FATAL EXCEPTION: main", f"Process: {PACKAGE}, PID: 500",
                         "java.lang.IllegalStateException: no", "\tat org.schabi.newpipe.A.b(x:1)"):
                self.log.read_line(line("AndroidRuntime", text))

        self.crawl({"start": ("Settings", [("Boom", "", crash), ("About", "", None)])})
        self.assertEqual(["Boom", "About"], self.phone.pressed)
        self.assertTrue(self.failed)
        self.assertIn("- ❌ Crash: java.lang.IllegalStateException: no\n", self.report)
        self.assertIn("Press 'Boom'", self.report)

    def test_part_that_does_not_open_fails(self):
        self.crawl({}, opens=False)
        self.assertIn("Nothing could be pressed in this part of the app: settings", self.report)


class ScreenReaderTest(unittest.TestCase):
    def test_not_used_when_it_can_not_be_built(self):
        reader = ScreenReader(None, "")
        reader.give_up("test")
        self.assertIsNone(reader.read())


if __name__ == "__main__":
    unittest.main()
