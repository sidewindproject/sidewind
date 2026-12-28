package org.schabi.newpipe.settings;

import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import org.schabi.newpipe.R;
import org.schabi.newpipe.util.external_communication.ShareUtils;

import java.util.HashSet;

public class SponsorBlockSettingsFragment extends BasePreferenceFragment {

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        addPreferencesFromResourceRegistry();

        openUrlOnClick(R.string.sponsor_block_home_page_key, R.string.sponsor_block_homepage_url);
        openUrlOnClick(R.string.sponsor_block_privacy_key,
                R.string.sponsor_block_privacy_policy_url);

        final Preference clearExcluded =
                findPreference(getString(R.string.sponsor_block_clear_whitelist_key));
        if (clearExcluded != null) {
            clearExcluded.setOnPreferenceClickListener(p -> {
                new AlertDialog.Builder(p.getContext())
                        .setMessage(R.string.sponsor_block_confirm_clear_whitelist)
                        .setPositiveButton(R.string.yes, (dialog, which) -> {
                            defaultPreferences.edit()
                                    .putStringSet(getString(R.string.sponsor_block_whitelist_key),
                                            new HashSet<>())
                                    .apply();
                            Toast.makeText(p.getContext(),
                                    R.string.sponsor_block_whitelist_cleared_toast,
                                    Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton(R.string.no, null)
                        .show();
                return true;
            });
        }
    }

    private void openUrlOnClick(@StringRes final int keyRes, @StringRes final int urlRes) {
        final Preference preference = findPreference(getString(keyRes));
        if (preference != null) {
            preference.setOnPreferenceClickListener(p -> {
                ShareUtils.openUrlInBrowser(requireContext(), getString(urlRes));
                return true;
            });
        }
    }
}
