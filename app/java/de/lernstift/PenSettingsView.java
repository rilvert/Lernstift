package de.lernstift;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import de.lernstift.overlay.R;

final class PenSettingsView extends LinearLayout {
    private static final int[] COLORS = {Color.BLACK, 0xff174b9c, 0xffa11a29};
    private static final int[] COLOR_NAMES = {R.string.color_black, R.string.color_blue, R.string.color_red};
    private static final int MIN_WIDTH = 2;
    private static final int MAX_WIDTH = 20;

    private final ImageButton[] swatches = new ImageButton[COLORS.length];
    private final SharedPreferences preferences;
    private final InkView ink;
    private final TextView widthLabel;
    private final SeekBar slider;
    private final CheckBox penOnly;
    private Context localized;
    private int colorIndex;
    private int width;

    PenSettingsView(Context context, InkView ink, Context localized, Runnable onPenOnlyChanged) {
        super(context);
        this.ink = ink;
        preferences = context.getSharedPreferences("pen", Context.MODE_PRIVATE);
        colorIndex = Math.max(0, Math.min(COLORS.length - 1, preferences.getInt("color", 0)));
        width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, preferences.getInt("width", 5)));

        setOrientation(VERTICAL);
        setPadding(dp(8), dp(4), dp(8), dp(6));
        LinearLayout colors = new LinearLayout(context);
        colors.setGravity(Gravity.CENTER);
        for (int index = 0; index < COLORS.length; index++) {
            ImageButton swatch = createSwatch(index);
            swatches[index] = swatch;
            colors.addView(swatch, new LayoutParams(dp(48), dp(48)));
        }
        addView(colors);

        widthLabel = new TextView(context);
        widthLabel.setTextColor(Color.BLACK);
        widthLabel.setGravity(Gravity.CENTER);
        addView(widthLabel);

        slider = new SeekBar(context);
        slider.setMax(MAX_WIDTH);
        slider.setMin(MIN_WIDTH);
        slider.setProgress(width);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                width = value;
                applyStyle();
                if (fromUser) {
                    preferences.edit().putInt("width", value).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        addView(slider, new LayoutParams(LayoutParams.MATCH_PARENT, dp(44)));
        penOnly = addOption();
        penOnly.setChecked(preferences.getBoolean("pen_only", true));
        penOnly.setOnClickListener(view -> {
            preferences.edit().putBoolean("pen_only", penOnly.isChecked()).apply();
            onPenOnlyChanged.run();
        });
        updateLanguage(localized);
        applyStyle();
    }

    private CheckBox addOption() {
        CheckBox option = new CheckBox(getContext());
        option.setTextColor(Color.BLACK);
        option.setButtonTintList(ColorStateList.valueOf(Color.BLACK));
        option.setMinHeight(dp(44));
        addView(option, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return option;
    }

    boolean isPenOnly() {
        return penOnly.isChecked();
    }

    private ImageButton createSwatch(int index) {
        ImageButton button = new ImageButton(getContext());
        button.setScaleType(ImageView.ScaleType.CENTER);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setSize(dp(24), dp(24));
        dot.setColor(COLORS[index]);
        button.setImageDrawable(dot);

        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.WHITE);
        ring.setStroke(dp(2), Color.BLACK);
        GradientDrawable plain = new GradientDrawable();
        plain.setColor(Color.TRANSPARENT);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_selected}, ring);
        background.addState(new int[]{}, plain);
        button.setBackground(background);
        button.setPadding(0, 0, 0, 0);
        button.setOnClickListener(view -> {
            colorIndex = index;
            applyStyle();
            preferences.edit().putInt("color", index).apply();
        });
        return button;
    }

    void updateLanguage(Context localized) {
        this.localized = localized;
        for (int index = 0; index < swatches.length; index++) {
            CharSequence name = localized.getText(COLOR_NAMES[index]);
            swatches[index].setContentDescription(name);
            swatches[index].setTooltipText(name);
        }
        slider.setContentDescription(localized.getText(R.string.stroke_width));
        penOnly.setText(localized.getText(R.string.pen_only));
        updateWidthLabel();
    }

    private void applyStyle() {
        for (int index = 0; index < swatches.length; index++) {
            swatches[index].setSelected(index == colorIndex);
        }
        updateWidthLabel();
        ink.setPenStyle(COLORS[colorIndex], width / 2f);
    }

    private void updateWidthLabel() {
        widthLabel.setText(localized.getString(R.string.stroke_width_value, width / 2f));
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}
