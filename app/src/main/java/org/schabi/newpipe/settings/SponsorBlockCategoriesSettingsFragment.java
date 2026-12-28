package org.schabi.newpipe.settings;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.preference.Preference;

import org.schabi.newpipe.R;
import org.schabi.newpipe.settings.custom.EditColorPreference;
import org.schabi.newpipe.util.SponsorBlockCategory;

public class SponsorBlockCategoriesSettingsFragment extends BasePreferenceFragment {

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        addPreferencesFromResourceRegistry();

        final Preference resetPreference =
                findPreference(getString(R.string.sponsor_block_category_reset_key));
        if (resetPreference == null) {
            return;
        }
        resetPreference.setOnPreferenceClickListener(p -> {
            new AlertDialog.Builder(p.getContext())
                    .setMessage(R.string.sponsor_block_confirm_reset_colors)
                    .setPositiveButton(R.string.yes, (dialog, which) -> {
                        resetColors();
                        Toast.makeText(p.getContext(), R.string.sponsor_block_reset_colors_toast,
                                Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(R.string.no, null)
                    .show();
            return true;
        });
    }

    private void resetColors() {
        final SharedPreferences.Editor editor = defaultPreferences.edit();
        for (final SponsorBlockCategory category : SponsorBlockCategory.values()) {
            final String key = getString(category.colorKey);
            final String color = EditColorPreference.formatColor(
                    ContextCompat.getColor(requireContext(), category.defaultColor));
            final EditColorPreference preference = findPreference(key);
            if (preference != null) {
                preference.setText(color); // also saves it
            } else {
                editor.putString(key, color);
            }
        }
        editor.apply();
    }
}
