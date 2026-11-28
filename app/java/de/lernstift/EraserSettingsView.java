package de.lernstift;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import de.lernstift.overlay.R;

final class EraserSettingsView extends LinearLayout {
    private static final int MIN_WIDTH = 4;
    private static final int MAX_WIDTH = 96;
    private static final int DEFAULT_WIDTH = 24;

    private final InkView ink;
    private final SharedPreferences preferences;
    private final RadioButton pixelEraser;
    private final RadioButton strokeEraser;
    private final TextView widthLabel;
    private final SeekBar slider;
    private Context localized;
    private int width;
    private boolean wholeStrokes;

    EraserSettingsView(Context context, InkView ink, Context localized) {
        super(context);
        this.ink = ink;
        preferences = context.getSharedPreferences("eraser", Context.MODE_PRIVATE);
        width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, preferences.getInt("width", DEFAULT_WIDTH)));
        wholeStrokes = preferences.getBoolean("whole_strokes", false);

        setOrientation(VERTICAL);
        setPadding(dp(8), dp(4), dp(8), dp(6));

        RadioGroup options = new RadioGroup(context);
        options.setOrientation(VERTICAL);
        pixelEraser = addOption(options);
        strokeEraser = addOption(options);
        options.check(wholeStrokes ? strokeEraser.getId() : pixelEraser.getId());
        options.setOnCheckedChangeListener((group, checkedId) -> {
            wholeStrokes = checkedId == strokeEraser.getId();
            preferences.edit().putBoolean("whole_strokes", wholeStrokes).apply();
            applyStyle();
        });
        addView(options);

        widthLabel = new TextView(context);
        widthLabel.setTextColor(Color.BLACK);
        widthLabel.setGravity(Gravity.CENTER);
        addView(widthLabel);

        slider = new SeekBar(context);
        slider.setMin(MIN_WIDTH);
        slider.setMax(MAX_WIDTH);
        slider.setProgress(width);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                width = progress;
                if (fromUser) {
                    preferences.edit().putInt("width", width).apply();
                }
                applyStyle();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        addView(slider, new LayoutParams(LayoutParams.MATCH_PARENT, dp(44)));
        updateLanguage(localized);
        applyStyle();
    }

    void updateLanguage(Context localized) {
        this.localized = localized;
        pixelEraser.setText(localized.getText(R.string.pixel_eraser));
        strokeEraser.setText(localized.getText(R.string.stroke_eraser));
        slider.setContentDescription(localized.getText(R.string.eraser_width));
        widthLabel.setText(localized.getString(R.string.eraser_width_value, width));
    }

    private void applyStyle() {
        widthLabel.setText(localized.getString(R.string.eraser_width_value, width));
        ink.setEraserStyle(width, wholeStrokes);
    }

    private RadioButton addOption(RadioGroup options) {
        RadioButton option = new RadioButton(getContext());
        option.setId(View.generateViewId());
        option.setTextColor(Color.BLACK);
        option.setButtonTintList(ColorStateList.valueOf(Color.BLACK));
        option.setMinHeight(dp(48));
        options.addView(option);
        return option;
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}
