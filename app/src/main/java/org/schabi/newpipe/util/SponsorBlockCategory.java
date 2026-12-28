package org.schabi.newpipe.util;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import org.schabi.newpipe.R;

/**
 * The SponsorBlock segment categories the app knows about, with everything needed to request,
 * mark and announce them. Adding a category means adding one entry here (plus its strings and
 * settings), instead of touching every place that handles categories.
 */
public enum SponsorBlockCategory {
    SPONSOR("sponsor", true,
            R.string.sponsor_block_category_sponsor_key,
            R.string.sponsor_block_category_sponsor_color_key,
            R.color.sponsor_segment,
            R.string.sponsor_block_skip_sponsor_toast),
    INTRO("intro", false,
            R.string.sponsor_block_category_intro_key,
            R.string.sponsor_block_category_intro_color_key,
            R.color.intro_segment,
            R.string.sponsor_block_skip_intro_toast),
    OUTRO("outro", false,
            R.string.sponsor_block_category_outro_key,
            R.string.sponsor_block_category_outro_color_key,
            R.color.outro_segment,
            R.string.sponsor_block_skip_outro_toast),
    INTERACTION("interaction", false,
            R.string.sponsor_block_category_interaction_key,
            R.string.sponsor_block_category_interaction_color_key,
            R.color.interaction_segment,
            R.string.sponsor_block_skip_interaction_toast),
    SELF_PROMO("selfpromo", false,
            R.string.sponsor_block_category_self_promo_key,
            R.string.sponsor_block_category_self_promo_color_key,
            R.color.self_promo_segment,
            R.string.sponsor_block_skip_self_promo_toast),
    NON_MUSIC("music_offtopic", false,
            R.string.sponsor_block_category_non_music_key,
            R.string.sponsor_block_category_non_music_color_key,
            R.color.non_music_segment,
            R.string.sponsor_block_skip_non_music_toast),
    PREVIEW("preview", false,
            R.string.sponsor_block_category_preview_key,
            R.string.sponsor_block_category_preview_color_key,
            R.color.preview_segment,
            R.string.sponsor_block_skip_preview_toast),
    HOOK("hook", false,
            R.string.sponsor_block_category_hook_key,
            R.string.sponsor_block_category_hook_color_key,
            R.color.hook_segment,
            R.string.sponsor_block_skip_hook_toast),
    FILLER("filler", false,
            R.string.sponsor_block_category_filler_key,
            R.string.sponsor_block_category_filler_color_key,
            R.color.filler_segment,
            R.string.sponsor_block_skip_filler_toast);

    /** The category name used by the SponsorBlock API. */
    @NonNull
    public final String apiName;
    /** Whether skipping this category is on when the user hasn't chosen. */
    public final boolean enabledByDefault;
    @StringRes
    public final int enabledKey;
    @StringRes
    public final int colorKey;
    @ColorRes
    public final int defaultColor;
    @StringRes
    public final int skipToast;

    SponsorBlockCategory(@NonNull final String apiName,
                         final boolean enabledByDefault,
                         @StringRes final int enabledKey,
                         @StringRes final int colorKey,
                         @ColorRes final int defaultColor,
                         @StringRes final int skipToast) {
        this.apiName = apiName;
        this.enabledByDefault = enabledByDefault;
        this.enabledKey = enabledKey;
        this.colorKey = colorKey;
        this.defaultColor = defaultColor;
        this.skipToast = skipToast;
    }

    /**
     * @param apiName a category name as returned by the SponsorBlock API
     * @return the matching category, or {@code null} for one this app does not handle
     */
    @Nullable
    public static SponsorBlockCategory fromApiName(@Nullable final String apiName) {
        for (final SponsorBlockCategory category : values()) {
            if (category.apiName.equals(apiName)) {
                return category;
            }
        }
        return null;
    }
}
