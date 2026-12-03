package de.lernstift;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.lernstift.overlay.R;

public final class MainActivity extends Activity {
    private TextView help;
    private Button startButton;
    private Button boardsButton;
    private Button languageButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(28);
        layout.addView(title);

        help = new TextView(this);
        help.setTextSize(17);
        help.setPadding(0, padding / 2, 0, padding);
        layout.addView(help);

        startButton = new Button(this);
        startButton.setOnClickListener(view -> startOverlay(false));
        layout.addView(startButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        boardsButton = new Button(this);
        boardsButton.setOnClickListener(view -> startOverlay(true));
        layout.addView(boardsButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        languageButton = new Button(this);
        languageButton.setOnClickListener(view -> {
            AppLanguage.toggle(this);
            updateText();
        });
        layout.addView(languageButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateText();
    }

    private void updateText() {
        Context localized = AppLanguage.localized(this);
        help.setText(localized.getText(R.string.launcher_help));
        startButton.setText(localized.getText(Settings.canDrawOverlays(this)
                ? R.string.start_overlay : R.string.allow_overlay));
        boardsButton.setText(localized.getText(R.string.boards));
        languageButton.setText(localized.getText(R.string.switch_language));
    }

    private void startOverlay(boolean openBoards) {
        if (!Settings.canDrawOverlays(this)) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(settings);
            return;
        }

        Intent service = new Intent(this, OverlayService.class);
        if (openBoards) {
            service.setAction(OverlayService.OPEN_BOARDS);
        }
        startForegroundService(service);
        finish();
    }
}
