package org.schabi.newpipe.settings.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import org.schabi.newpipe.R;
import org.schabi.newpipe.util.SponsorBlockSegments;
import org.schabi.newpipe.util.external_communication.ShareUtils;

/**
 * The SponsorBlock server url. Settings that need a server depend on this preference and are
 * disabled while no valid url is set.
 */
public class SponsorBlockApiUrlPreference extends Preference {
    public SponsorBlockApiUrlPreference(final Context context, final AttributeSet attrs,
                                        final int defStyleAttr, final int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public SponsorBlockApiUrlPreference(final Context context, final AttributeSet attrs,
                                        final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public SponsorBlockApiUrlPreference(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public SponsorBlockApiUrlPreference(final Context context) {
        super(context);
    }

    @NonNull
    private String getDefaultUrl() {
        return getContext().getString(R.string.sponsor_block_default_api_url);
    }

    @Nullable
    private String getUrl() {
        return getPersistedString(getDefaultUrl());
    }

    @Override
    public boolean shouldDisableDependents() {
        return SponsorBlockSegments.normalizeApiUrl(getUrl()) == null
                || super.shouldDisableDependents();
    }

    @Nullable
    @Override
    public CharSequence getSummary() {
        final String stored = getUrl();
        final String url = SponsorBlockSegments.normalizeApiUrl(stored);
        if (url != null) {
            return url;
        }
        // e.g. an http:// address from an older version or a backup
        return stored == null || stored.trim().isEmpty()
                ? super.getSummary()
                : getContext().getString(R.string.sponsor_block_api_url_invalid_summary,
                        stored.trim());
    }

    @Override
    protected void onClick() {
        super.onClick();
        final Context context = getContext();

        final View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_sponsor_block_api_url, null);
        final EditText editText = dialogView.findViewById(R.id.api_url_edit);
        editText.setText(getUrl());
        editText.setSelection(editText.getText().length());

        dialogView.findViewById(R.id.icon_api_url_help)
                .setOnClickListener(v -> showHelpDialog(editText));

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(dialogView)
                .setTitle(R.string.sponsor_block_api_url_title)
                // set below, so an invalid url can keep the dialog open
                .setPositiveButton(R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow()
                    .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    final String input = editText.getText().toString().trim();
                    final String url = SponsorBlockSegments.normalizeApiUrl(input);
                    if (!input.isEmpty() && url == null) {
                        Toast.makeText(context, R.string.sponsor_block_invalid_api_url_toast,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    // an empty url turns SponsorBlock off
                    setUrl(url == null ? "" : url);
                    dialog.dismiss();
                }));
        editText.requestFocus();
        dialog.show();
    }

    private void setUrl(@NonNull final String url) {
        if (!callChangeListener(url)) {
            return;
        }
        persistString(url);
        notifyDependencyChange(shouldDisableDependents());
        notifyChanged();
    }

    private void showHelpDialog(@NonNull final EditText editText) {
        final Context context = getContext();
        final View helpView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_sponsor_block_api_url_help, null);
        helpView.findViewById(R.id.sponsor_block_privacy_policy_button)
                .setOnClickListener(v -> ShareUtils.openUrlInBrowser(context,
                        context.getString(R.string.sponsor_block_privacy_policy_url)));

        new AlertDialog.Builder(context)
                .setView(helpView)
                .setPositiveButton(R.string.sponsor_block_use_official_server,
                        (d, which) -> editText.setText(getDefaultUrl()))
                .setNeutralButton(R.string.close, null)
                .show();
    }
}
