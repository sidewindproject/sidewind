package org.schabi.newpipe.settings.custom;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.EditTextPreference;
import androidx.preference.PreferenceViewHolder;

import org.schabi.newpipe.R;
import org.schabi.newpipe.util.SponsorBlockUtils;

import java.util.Locale;

/**
 * A color typed in as text, such as {@code #FF00D400}, shown as a swatch next to the title.
 * Values that are not colors are refused.
 */
public class EditColorPreference extends EditTextPreference {
    @Nullable
    private View swatch;

    public EditColorPreference(final Context context, final AttributeSet attrs,
                               final int defStyleAttr, final int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        init();
    }

    public EditColorPreference(final Context context, final AttributeSet attrs,
                               final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    public EditColorPreference(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public EditColorPreference(final Context context) {
        super(context);
        init();
    }

    private void init() {
        setWidgetLayoutResource(R.layout.preference_edit_color);
        setOnPreferenceChangeListener((preference, newValue) -> {
            final Integer color = SponsorBlockUtils.parseColor((String) newValue);
            if (color == null) {
                Toast.makeText(getContext(), R.string.invalid_color_toast, Toast.LENGTH_SHORT)
                        .show();
                return false;
            }
            showColor(color);
            return true;
        });
    }

    // Formats a color the way it is stored, e.g. #FF00D400.
    @NonNull
    public static String formatColor(final int color) {
        return String.format(Locale.ROOT, "#%08X", color);
    }

    @Override
    public void onBindViewHolder(@NonNull final PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        swatch = holder.findViewById(R.id.segment_color_view);
        final Integer color = SponsorBlockUtils.parseColor(getText());
        showColor(color == null ? Color.TRANSPARENT : color);
    }

    private void showColor(final int color) {
        if (swatch != null) {
            swatch.setBackgroundColor(color);
        }
    }
}
