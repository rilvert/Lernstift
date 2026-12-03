package de.lernstift;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.SQLException;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import de.lernstift.overlay.R;

public final class OverlayService extends Service {
    static final String OPEN_BOARDS = "de.lernstift.overlay.OPEN_BOARDS";
    static final String EXPORT_FINISHED = "de.lernstift.overlay.EXPORT_FINISHED";
    private static final String CHANNEL = "drawing";
    private static final String STOP = "de.lernstift.overlay.STOP";
    private static final long BOARD_AUTOSAVE_MS = 300;
    private static final int DRAWING_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    private static final int INK_FLAGS = DRAWING_FLAGS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    private static final int[][] BUTTON_STATES = {{android.R.attr.state_selected}, {}};
    private static final ColorStateList BUTTON_BACKGROUND =
            new ColorStateList(BUTTON_STATES, new int[]{Color.BLACK, Color.TRANSPARENT});
    private static final ColorStateList BUTTON_ICON =
            new ColorStateList(BUTTON_STATES, new int[]{Color.WHITE, Color.BLACK});

    private final SharedPreferences.OnSharedPreferenceChangeListener languageListener =
            (preferences, key) -> {
                if (AppLanguage.ENGLISH.equals(key)) {
                    updateLanguage();
                }
            };
    private final Runnable syncBooxPen = this::updateBooxPen;
    private final Handler boardSaveTiming = new Handler(Looper.getMainLooper());
    private final Runnable autosaveBoard = this::autosaveBoardInk;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            screenAwake = Intent.ACTION_SCREEN_ON.equals(intent.getAction());
            updateBooxPen();
            if (!screenAwake) {
                ink.endStroke();
                saveBoard(false);
            }
        }
    };
    private final BroadcastReceiver exportReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (exporting) {
                exporting = false;
                toolbar.setVisibility(View.VISIBLE);
                updateCanvas();
            }
        }
    };
    private Context localized;
    private Context themed;
    private WindowManager windows;
    private InkView ink;
    private BoardStore boardStore;
    private BoardMinimap minimap;
    private WindowManager.LayoutParams minimapParams;
    private LinearLayout toolbar;
    private LinearLayout primaryTools;
    private final List<ImageButton> toolbarButtons = new ArrayList<>();
    private final List<ImageButton> boardButtons = new ArrayList<>();
    private final List<AlertDialog> dialogs = new ArrayList<>();
    private LinearLayout boardTools;
    private LinearLayout selectionTools;
    private TextView selectionHint;
    private Button selectCancel;
    private Button selectNext;
    private PenSettingsView penSettings;
    private EraserSettingsView eraserSettings;
    private boolean toolbarAdded;
    private boolean minimapAdded;
    private boolean exportReceiverRegistered;
    private WindowManager.LayoutParams inkParams;
    private float passthroughOpacity;
    private ImageButton drawButton;
    private ImageButton eraseButton;
    private ImageButton useButton;
    private ImageButton visibilityButton;
    private ImageButton paperButton;
    private ImageButton clearButton;
    private ImageButton boardsButton;
    private ImageButton panButton;
    private ImageButton mapButton;
    private ImageButton gridButton;
    private boolean inkVisible = true;
    private boolean whitePaper;
    private boolean gridPaper;
    private SharedPreferences paperSettings;
    private InkView.PaperPattern paperPattern;
    private int paperSpacing;
    private boolean screenAwake;
    private boolean screenReceiverRegistered;
    private BooxPen booxPen;
    private boolean booxEnabled;
    private boolean showMinimap = true;
    private boolean toolbarCollapsed;
    private boolean exporting;
    private boolean stopping;
    private Mode mode;
    private Mode modeBeforeUse = Mode.DRAW;
    private Mode modeBeforePan;
    private Mode modeBeforeSelection;

    private enum Mode { DRAW, DRAW_AND_USE, ERASE, USE, PAN, SELECT }

    @Override
    public void onCreate() {
        super.onCreate();
        localized = AppLanguage.localized(this);
        themed = new ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar);
        boardStore = new BoardStore(this);
        paperSettings = getSharedPreferences("paper", MODE_PRIVATE);
        paperPattern = paperSettings.getBoolean("lined", false)
                ? InkView.PaperPattern.RULED : InkView.PaperPattern.GRID;
        paperSpacing = Math.max(12, Math.min(48, paperSettings.getInt("spacing", 24)));
        AppLanguage.preferences(this).registerOnSharedPreferenceChangeListener(languageListener);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if ((intent != null && STOP.equals(intent.getAction())) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (toolbar == null) {
            showNotification();
            try {
                showOverlay();
            } catch (WindowManager.BadTokenException | SecurityException error) {
                Toast.makeText(this, localized.getText(R.string.overlay_unavailable),
                        Toast.LENGTH_LONG).show();
                stopSelf();
            }
        }
        if (toolbarAdded && intent != null && OPEN_BOARDS.equals(intent.getAction())) {
            openBoards();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        boardSaveTiming.removeCallbacks(autosaveBoard);
        if (ink != null) {
            ink.endStroke();
            saveBoard(true);
        }
        AppLanguage.preferences(this).unregisterOnSharedPreferenceChangeListener(languageListener);
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver);
        }
        if (exportReceiverRegistered) {
            unregisterReceiver(exportReceiver);
        }
        for (AlertDialog dialog : new ArrayList<>(dialogs)) {
            dialog.dismiss();
        }
        if (booxPen != null) {
            ink.removeCallbacks(syncBooxPen);
            booxPen.stop();
        }
        if (toolbarAdded) {
            windows.removeViewImmediate(toolbar);
        }
        if (minimapAdded) {
            windows.removeViewImmediate(minimap);
        }
        if (ink != null) {
            windows.removeViewImmediate(ink);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        boardStore.close();
        super.onDestroy();
    }

    private void showOverlay() {
        windows = getSystemService(WindowManager.class);
        InkView drawingSurface = new InkView(this);
        int full = WindowManager.LayoutParams.MATCH_PARENT;
        inkParams = overlayParams(full, full);
        // Android checks the opacity of the entire window, including clear pixels.
        passthroughOpacity = getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch();
        inkParams.flags = INK_FLAGS | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        inkParams.alpha = passthroughOpacity;
        windows.addView(drawingSurface, inkParams);
        ink = drawingSurface;

        minimap = new BoardMinimap(this, ink, this::prepareBoardNavigation);
        minimap.setContentDescription(localized.getText(R.string.minimap));
        minimap.setVisibility(View.GONE);
        minimapParams = overlayParams(dp(108), dp(108));
        minimapParams.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        minimapParams.x = dp(10);
        minimapParams.y = dp(10);
        minimapParams.flags = DRAWING_FLAGS | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.addView(minimap, minimapParams);
        minimapAdded = true;
        minimap.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> scheduleBooxPen());
        ink.onBoardChanged = () -> {
            if (!stopping && !boardSaveTiming.hasCallbacks(autosaveBoard)) {
                boardSaveTiming.postDelayed(autosaveBoard, BOARD_AUTOSAVE_MS);
            }
        };
        ink.onViewportChanged = () -> {
            minimap.invalidate();
            updateSelectionButton();
            scheduleBooxPen();
        };
        ink.onMarkerRequested = this::requestMarker;

        toolbar = new LinearLayout(this) {
            @Override
            public boolean dispatchHoverEvent(MotionEvent event) {
                if (event.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT) {
                    releaseIdlePenPreview();
                }
                return super.dispatchHoverEvent(event);
            }

            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    releaseIdlePenPreview();
                }
                return super.dispatchTouchEvent(event);
            }
        };
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setGravity(Gravity.CENTER_HORIZONTAL);
        toolbar.setPadding(dp(4), dp(2), dp(4), dp(2));
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(Color.WHITE);
        frame.setStroke(dp(1), Color.BLACK);
        frame.setCornerRadius(dp(8));
        toolbar.setBackground(frame);

        primaryTools = new LinearLayout(this);
        toolbar.addView(primaryTools);
        boardTools = new LinearLayout(this);
        toolbar.addView(boardTools);
        boolean hasFastPen = BooxPen.isBoox();
        penSettings = new PenSettingsView(this, ink, localized, this::onPenOnlyChanged);
        penSettings.setVisibility(View.GONE);
        toolbar.addView(penSettings, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        eraserSettings = new EraserSettingsView(this, ink, localized);
        eraserSettings.setVisibility(View.GONE);
        toolbar.addView(eraserSettings, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        int wrap = WindowManager.LayoutParams.WRAP_CONTENT;
        WindowManager.LayoutParams barParams = overlayParams(wrap, wrap);
        barParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        barParams.y = dp(4);
        ImageButton handle = addButton(R.drawable.ic_move,
                R.string.collapse_toolbar, null);
        handle.setOnClickListener(view -> toggleToolbar(handle, barParams));
        int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int left;
            private int top;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        left = barParams.x;
                        top = barParams.y;
                        dragging = false;
                        view.setPressed(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startX;
                        float dy = event.getRawY() - startY;
                        if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                            dragging = true;
                            view.setPressed(false);
                        }
                        if (dragging) {
                            moveToolbar(barParams, left + Math.round(dx), top + Math.round(dy),
                                    toolbar.getWidth(), toolbar.getHeight());
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        view.setPressed(false);
                        if (!dragging && Math.hypot(event.getRawX() - startX,
                                event.getRawY() - startY) <= touchSlop) {
                            view.performClick();
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        break;
                    default:
                        break;
                }
                return true;
            }
        });
        drawButton = addButton(R.drawable.ic_pen, R.string.draw, view -> toggleDraw());
        drawButton.setOnLongClickListener(view -> toggleToolSettings(penSettings));
        eraseButton = addButton(R.drawable.ic_eraser, R.string.erase, view -> setMode(Mode.ERASE));
        eraseButton.setOnLongClickListener(view -> toggleToolSettings(eraserSettings));
        useButton = addButton(R.drawable.ic_touch, R.string.interact, view -> toggleAppUse());
        if (hasFastPen) {
            booxEnabled = true;
            booxPen = new BooxPen(ink, this::fallBackFromBoox);
            toolbar.getViewTreeObserver().addOnGlobalLayoutListener(this::updateBooxPen);
            ink.addOnLayoutChangeListener((view, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> updateBooxPen());
        }
        visibilityButton = addButton(R.drawable.ic_eye, R.string.hide_ink,
                view -> setInkVisible(!inkVisible));
        paperButton = addButton(R.drawable.ic_paper, R.string.show_paper,
                view -> togglePaper());
        clearButton = addButton(R.drawable.ic_clear, R.string.clear_canvas, view -> requestClear());
        addButton(R.drawable.ic_close, R.string.close_canvas, view -> stopSelf());
        addBoardTools();

        layoutToolbar(getResources().getConfiguration());
        windows.addView(toolbar, barParams);
        toolbarAdded = true;
        IntentFilter exportFilter = new IntentFilter(EXPORT_FINISHED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(exportReceiver, exportFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(exportReceiver, exportFilter, getPackageName() + ".INTERNAL", null);
        }
        exportReceiverRegistered = true;
        if (booxPen != null) {
            screenAwake = getSystemService(PowerManager.class).isInteractive();
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenReceiver, filter);
            screenReceiverRegistered = true;
        }
        setMode(canCombineInput() ? Mode.DRAW_AND_USE : Mode.DRAW);
    }

    private void toggleToolbar(ImageButton handle, WindowManager.LayoutParams barParams) {
        boolean collapsed = !handle.isSelected();
        toolbarCollapsed = collapsed;
        int oldWidth = toolbar.getWidth();
        for (ImageButton button : toolbarButtons) {
            if (button != handle) {
                button.setVisibility(collapsed ? View.GONE : View.VISIBLE);
            }
        }
        if (collapsed) {
            hideToolSettings();
        }
        updateBoardTools();
        handle.setSelected(collapsed);
        labelButton(handle, collapsed ? R.string.expand_toolbar : R.string.collapse_toolbar);

        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        toolbar.measure(unspecified, unspecified);
        int width = toolbar.getMeasuredWidth();
        // Keep the left edge in place as the centered window changes width.
        int x = barParams.x + (width - oldWidth) / 2;
        moveToolbar(barParams, x, barParams.y, width, toolbar.getMeasuredHeight());
    }

    private void moveToolbar(WindowManager.LayoutParams params, int x, int y, int width, int height) {
        WindowMetrics metrics = windows.getCurrentWindowMetrics();
        Rect bounds = metrics.getBounds();
        Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int halfWidth = Math.max(0, (bounds.width() - insets.left - insets.right - width) / 2);
        int maxY = Math.max(0, bounds.height() - insets.top - insets.bottom - height);
        params.x = Math.max(-halfWidth, Math.min(halfWidth, x));
        params.y = Math.max(0, Math.min(maxY, y));
        windows.updateViewLayout(toolbar, params);
        scheduleBooxPen();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (toolbarAdded) {
            if (booxEnabled) {
                booxPen.stop();
            }
            layoutToolbar(configuration);
            scheduleBooxPen();
        }
    }

    private void layoutToolbar(Configuration configuration) {
        primaryTools.removeAllViews();
        boardTools.removeAllViews();
        int screenWidth = configuration.screenWidthDp > 0
                ? dp(configuration.screenWidthDp) : getResources().getDisplayMetrics().widthPixels;
        int cellWidth = Math.max(1, Math.min(dp(48), (screenWidth - dp(8)) / toolbarButtons.size()));
        for (ImageButton button : toolbarButtons) {
            primaryTools.addView(button, new LinearLayout.LayoutParams(cellWidth, dp(48)));
        }
        // Align the board tools with the main toolbar, leaving space below its handle.
        boardTools.addView(new Space(this), new LinearLayout.LayoutParams(cellWidth, 1));
        for (ImageButton button : boardButtons) {
            boardTools.addView(button, new LinearLayout.LayoutParams(cellWidth, dp(48)));
        }
    }

    private boolean canCombineInput() {
        return booxEnabled && penSettings.isPenOnly();
    }

    private void toggleDraw() {
        if (mode == Mode.DRAW_AND_USE) {
            modeBeforeUse = Mode.DRAW;
            setMode(Mode.USE);
        } else {
            setMode(mode == Mode.USE && canCombineInput() ? Mode.DRAW_AND_USE : Mode.DRAW);
        }
    }

    private void toggleAppUse() {
        if (mode == Mode.DRAW_AND_USE) {
            setMode(Mode.DRAW);
        } else if (mode == Mode.DRAW && canCombineInput()) {
            setMode(Mode.DRAW_AND_USE);
        } else if (mode == Mode.USE) {
            setMode(modeBeforeUse);
        } else {
            modeBeforeUse = mode == Mode.SELECT ? modeBeforeSelection : mode;
            setMode(Mode.USE);
        }
    }

    private void setMode(Mode mode) {
        this.mode = mode == Mode.DRAW_AND_USE && !canCombineInput() ? Mode.DRAW : mode;
        if (this.mode != Mode.USE) {
            inkVisible = true;
        }
        hideToolSettings();
        updateCanvas();
        updateModeButtons();
    }

    private void updateModeButtons() {
        drawButton.setSelected(mode == Mode.DRAW || mode == Mode.DRAW_AND_USE);
        eraseButton.setSelected(mode == Mode.ERASE);
        useButton.setSelected(mode == Mode.USE || mode == Mode.DRAW_AND_USE);
        panButton.setSelected(mode == Mode.PAN);
    }

    private void onPenOnlyChanged() {
        if (mode == Mode.DRAW_AND_USE && !canCombineInput()) {
            mode = Mode.USE;
            modeBeforeUse = Mode.DRAW;
            updateModeButtons();
        }
        updateCanvas();
    }

    private boolean toggleToolSettings(View settings) {
        boolean open = settings.getVisibility() != View.VISIBLE;
        hideToolSettings();
        if (open) {
            settings.setVisibility(View.VISIBLE);
            updateBooxPen();
        } else {
            scheduleBooxPen();
        }
        return true;
    }

    private void hideToolSettings() {
        penSettings.setVisibility(View.GONE);
        eraserSettings.setVisibility(View.GONE);
    }

    private void setInkVisible(boolean visible) {
        if (inkVisible == visible) {
            return;
        }
        inkVisible = visible;
        if (!visible && mode == Mode.PAN) {
            mode = modeBeforePan;
            updateModeButtons();
        }
        updateCanvas();
    }

    private void togglePaper() {
        if (mode == Mode.USE || mode == Mode.DRAW_AND_USE) {
            whitePaper = true;
            setMode(Mode.DRAW);
            return;
        }
        whitePaper = !(inkVisible && whitePaper);
        if (whitePaper && !inkVisible) {
            setInkVisible(true);
        } else {
            updateCanvas();
        }
    }

    private void toggleGrid() {
        if (mode == Mode.USE) {
            gridPaper = true;
            setMode(Mode.DRAW);
            return;
        }
        gridPaper = !(inkVisible && gridPaper);
        if (gridPaper && !inkVisible) {
            setInkVisible(true);
        } else {
            updateCanvas();
        }
    }

    private void updateCanvas() {
        boolean visible = inkVisible && !exporting;
        boolean usingApp = mode == Mode.USE || mode == Mode.DRAW_AND_USE;
        boolean paperVisible = visible && whitePaper && !usingApp;
        boolean gridVisible = visible && gridPaper && mode != Mode.USE;
        boolean active = visible && !usingApp && dialogs.isEmpty();
        boolean touchThrough = !visible || (mode != Mode.PAN
                && ((!paperVisible && !active) || !dialogs.isEmpty()));

        ink.endStroke();
        ink.setEraserSelected(mode == Mode.ERASE);
        ink.setTouchInput(active, mode == Mode.DRAW && penSettings.isPenOnly());
        ink.setPaperPattern(gridVisible, paperPattern, paperSpacing);
        ink.setMarkersVisible(visible && !usingApp);
        if (ink.viewport() != null) {
            BoardViewport.Gesture gesture = BoardViewport.Gesture.DRAW;
            if (mode == Mode.PAN) {
                gesture = BoardViewport.Gesture.PAN;
            } else if (mode == Mode.SELECT) {
                gesture = BoardViewport.Gesture.SELECT;
            }
            ink.viewport().setGesture(gesture);
        }
        if (booxPen != null && !canUseBooxPen()) {
            booxPen.stop();
        }
        ink.setBackgroundColor(paperVisible ? Color.WHITE : Color.TRANSPARENT);
        ink.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        inkParams.flags = INK_FLAGS;
        inkParams.alpha = 1f;
        if (touchThrough) {
            inkParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            inkParams.alpha = passthroughOpacity;
        }
        windows.updateViewLayout(ink, inkParams);
        updateMinimap(active && mode != Mode.SELECT);
        updateBoardTools();
        scheduleBooxPen();

        visibilityButton.setImageResource(inkVisible ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        visibilityButton.setSelected(!inkVisible);
        labelButton(visibilityButton, inkVisible ? R.string.hide_ink : R.string.show_ink);
        paperButton.setSelected(paperVisible);
        labelButton(paperButton, paperVisible ? R.string.hide_paper : R.string.show_paper);
        gridButton.setSelected(gridVisible);
        updatePatternButton();
    }

    private void fallBackFromBoox() {
        booxEnabled = false;
        if (mode == Mode.DRAW_AND_USE) {
            mode = Mode.DRAW;
            updateModeButtons();
        }
        updateCanvas();
        Toast.makeText(this, localized.getText(R.string.boox_pen_unavailable), Toast.LENGTH_LONG).show();
    }

    private boolean canUseBooxPen() {
        return booxEnabled && inkVisible && screenAwake && !exporting && dialogs.isEmpty()
                && (mode == Mode.DRAW || mode == Mode.DRAW_AND_USE)
                && penSettings.getVisibility() != View.VISIBLE
                && eraserSettings.getVisibility() != View.VISIBLE;
    }

    private void scheduleBooxPen() {
        if (canUseBooxPen()) {
            ink.removeCallbacks(syncBooxPen);
            ink.post(syncBooxPen);
        }
    }

    private void updateBooxPen() {
        if (booxPen == null || !toolbarAdded) {
            return;
        }
        if (canUseBooxPen()) {
            Rect bounds = ink.viewport() == null ? new Rect(0, 0, ink.getWidth(), ink.getHeight())
                    : ink.viewport().screenBounds();
            // In the combined mode the BOOX reader handles the pen while the window passes taps through.
            booxPen.updateBounds(toolbar, minimap, bounds);
        } else {
            booxPen.stop();
        }
    }

    private void addBoardTools() {
        boardsButton = addBoardButton(R.drawable.ic_board, R.string.boards, view -> openBoards());
        ImageButton fitButton = addBoardButton(R.drawable.ic_fit, R.string.fit_board,
                view -> navigateBoard(() -> ink.viewport().fit(ink.board().layer.contentBounds())));
        fitButton.setOnLongClickListener(view -> {
            showZoomControls();
            return true;
        });
        panButton = addBoardButton(R.drawable.ic_board_hand, R.string.pan_board, view -> toggleBoardPan());
        mapButton = addBoardButton(R.drawable.ic_minimap, R.string.minimap, view -> {
            showMinimap = !showMinimap;
            updateCanvas();
        });
        gridButton = addBoardButton(R.drawable.ic_grid, R.string.grid_paper, view -> toggleGrid());
        gridButton.setOnLongClickListener(view -> {
            showPaperSettings();
            return true;
        });
        addBoardButton(R.drawable.ic_pin, R.string.markers, view -> showMarkers());
        addBoardButton(R.drawable.ic_export, R.string.export, view -> chooseExport());

        selectionTools = new LinearLayout(this);
        selectionTools.setGravity(Gravity.CENTER);
        selectionHint = new TextView(this);
        selectionHint.setTextColor(Color.BLACK);
        selectionHint.setText(localized.getText(R.string.area_hint));
        selectionTools.addView(selectionHint);
        selectCancel = new Button(themed, null, android.R.attr.borderlessButtonStyle);
        selectCancel.setText(localized.getText(R.string.cancel));
        selectCancel.setOnClickListener(view -> setMode(modeBeforeSelection));
        selectionTools.addView(selectCancel);
        selectNext = new Button(themed, null, android.R.attr.borderlessButtonStyle);
        selectNext.setText(localized.getText(R.string.next));
        selectNext.setOnClickListener(view -> chooseExportFormat(ink.viewport().selectedArea()));
        selectionTools.addView(selectNext);
        selectionTools.setVisibility(View.GONE);
        toolbar.addView(selectionTools);
    }

    private void updatePatternButton() {
        boolean lined = paperPattern == InkView.PaperPattern.RULED;
        gridButton.setImageResource(lined ? R.drawable.ic_ruled_paper : R.drawable.ic_grid);
        labelButton(gridButton, lined ? R.string.lined_paper : R.string.grid_paper);
    }

    private void showPaperSettings() {
        LinearLayout content = new LinearLayout(themed);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), 0, dp(20), 0);
        RadioGroup patterns = new RadioGroup(themed);
        RadioButton grid = new RadioButton(themed);
        grid.setId(View.generateViewId());
        grid.setText(localized.getText(R.string.grid_paper));
        patterns.addView(grid);
        RadioButton lines = new RadioButton(themed);
        lines.setId(View.generateViewId());
        lines.setText(localized.getText(R.string.lined_paper));
        patterns.addView(lines);
        patterns.check(paperPattern == InkView.PaperPattern.GRID ? grid.getId() : lines.getId());
        content.addView(patterns);

        TextView spacingLabel = new TextView(themed);
        spacingLabel.setText(localized.getString(R.string.paper_spacing_value, paperSpacing));
        content.addView(spacingLabel);
        SeekBar spacing = new SeekBar(themed);
        spacing.setContentDescription(localized.getText(R.string.paper_spacing));
        spacing.setMin(12);
        spacing.setMax(48);
        spacing.setProgress(paperSpacing);
        spacing.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                spacingLabel.setText(localized.getString(R.string.paper_spacing_value, value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        content.addView(spacing, new LinearLayout.LayoutParams(-1, dp(44)));

        showDialog(new AlertDialog.Builder(themed)
                .setTitle(localized.getText(R.string.paper_pattern))
                .setView(content)
                .setNegativeButton(localized.getText(R.string.cancel), null)
                .setPositiveButton(localized.getText(R.string.confirm), (dialog, button) -> {
                    paperPattern = patterns.getCheckedRadioButtonId() == lines.getId()
                            ? InkView.PaperPattern.RULED : InkView.PaperPattern.GRID;
                    paperSpacing = spacing.getProgress();
                    paperSettings.edit()
                            .putBoolean("lined", paperPattern == InkView.PaperPattern.RULED)
                            .putInt("spacing", paperSpacing).apply();
                    gridPaper = true;
                    if (mode == Mode.USE) {
                        setMode(Mode.DRAW);
                    } else {
                        inkVisible = true;
                        updateCanvas();
                    }
                }).create());
    }

    private void requestMarker(float x, float y, float zoom) {
        BoardSession board = ink.board();
        if (stopping || board == null || !dialogs.isEmpty() || !canNavigateBoard()) {
            return;
        }
        EditText name = new EditText(themed);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        name.setHint(localized.getText(R.string.marker_name));
        LinearLayout content = new LinearLayout(themed);
        content.setPadding(dp(20), 0, dp(20), 0);
        content.addView(name, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(themed)
                .setTitle(localized.getText(R.string.add_marker))
                .setView(content)
                .setNegativeButton(localized.getText(R.string.cancel), null)
                .setPositiveButton(localized.getText(R.string.confirm), null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {
                    String label = name.getText().toString().trim();
                    if (label.isEmpty()) {
                        name.setError(localized.getText(R.string.marker_name_required));
                        return;
                    }
                    try {
                        board.addMarker(label, x, y, zoom);
                        ink.invalidate();
                        dialog.dismiss();
                    } catch (SQLException error) {
                        storageError(error);
                    }
                }));
        name.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        showDialog(dialog);
    }

    private void showMarkers() {
        BoardSession board = ink.board();
        ScrollView scroll = new ScrollView(themed);
        LinearLayout rows = new LinearLayout(themed);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16), 0, dp(16), 0);
        scroll.addView(rows);
        AlertDialog dialog = new AlertDialog.Builder(themed)
                .setTitle(localized.getText(R.string.markers))
                .setView(scroll)
                .setPositiveButton(localized.getText(R.string.confirm), null)
                .create();
        populateMarkerList(board, rows, dialog);
        showDialog(dialog);
    }

    private void populateMarkerList(BoardSession board, LinearLayout rows, AlertDialog dialog) {
        rows.removeAllViews();
        if (board.markers.isEmpty()) {
            TextView empty = new TextView(themed);
            empty.setText(localized.getText(R.string.no_markers));
            empty.setPadding(dp(8), dp(12), dp(8), dp(12));
            rows.addView(empty);
            return;
        }
        for (BoardStore.Marker marker : board.markers) {
            LinearLayout row = new LinearLayout(themed);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Button name = new Button(themed, null, android.R.attr.borderlessButtonStyle);
            name.setAllCaps(false);
            name.setTextColor(Color.BLACK);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            name.setText(marker.name);
            name.setOnClickListener(view -> {
                navigateBoard(() -> {
                    ink.viewport().goToMarker(marker);
                    if (mode == Mode.USE || mode == Mode.DRAW_AND_USE) {
                        toggleBoardPan();
                    }
                });
                dialog.dismiss();
            });
            row.addView(name, new LinearLayout.LayoutParams(0, dp(48), 1f));

            ImageButton delete = makeButton(R.drawable.ic_clear, R.string.delete,
                    view -> confirmMarkerDeletion(board, marker, rows, dialog));
            String label = localized.getString(R.string.delete_marker_named, marker.name);
            delete.setContentDescription(label);
            delete.setTooltipText(label);
            row.addView(delete, new LinearLayout.LayoutParams(dp(48), dp(48)));
            rows.addView(row);
        }
    }

    private void confirmMarkerDeletion(BoardSession board, BoardStore.Marker marker,
            LinearLayout rows, AlertDialog list) {
        showDialog(new AlertDialog.Builder(themed)
                .setMessage(localized.getString(R.string.delete_entry, marker.name))
                .setNegativeButton(localized.getText(R.string.cancel), null)
                .setPositiveButton(localized.getText(R.string.delete), (dialog, button) -> {
                    try {
                        board.deleteMarker(marker);
                        populateMarkerList(board, rows, list);
                        ink.invalidate();
                    } catch (SQLException error) {
                        storageError(error);
                    }
                })
                .create());
    }

    private void showZoomControls() {
        LinearLayout controls = new LinearLayout(themed);
        controls.setGravity(Gravity.CENTER);
        controls.addView(makeButton(R.drawable.ic_zoom_out, R.string.zoom_out,
                view -> navigateBoard(() -> ink.viewport().zoomBy(1f / 1.4f))),
                new LinearLayout.LayoutParams(dp(56), dp(48)));
        controls.addView(makeButton(R.drawable.ic_zoom_in, R.string.zoom_in,
                view -> navigateBoard(() -> ink.viewport().zoomBy(1.4f))),
                new LinearLayout.LayoutParams(dp(56), dp(48)));
        showDialog(new AlertDialog.Builder(themed)
                .setTitle(localized.getText(R.string.board_zoom))
                .setView(controls)
                .setPositiveButton(localized.getText(R.string.confirm), null)
                .create());
    }

    private void toggleBoardPan() {
        if (mode == Mode.PAN) {
            setMode(modeBeforePan);
        } else {
            modeBeforePan = mode;
            setMode(Mode.PAN);
        }
    }

    private ImageButton addBoardButton(int icon, int label, View.OnClickListener listener) {
        ImageButton button = makeButton(icon, label, listener);
        boardButtons.add(button);
        return button;
    }

    private void updateBoardTools() {
        BoardSession board = ink.board();
        boolean hasBoard = board != null;
        boolean selecting = mode == Mode.SELECT;
        boardsButton.setSelected(hasBoard);
        boardsButton.setTooltipText(hasBoard ? board.entry.name : localized.getText(R.string.boards));
        labelButton(clearButton, hasBoard ? R.string.clear_board : R.string.clear_canvas);
        boardTools.setVisibility(!toolbarCollapsed && !selecting ? View.VISIBLE : View.GONE);
        selectionTools.setVisibility(!toolbarCollapsed && selecting ? View.VISIBLE : View.GONE);
        mapButton.setSelected(hasBoard && showMinimap);
        for (ImageButton button : boardButtons) {
            boolean available = hasBoard || button == boardsButton || button == gridButton;
            button.setEnabled(available);
            button.setAlpha(available ? 1f : 0.35f);
        }
        updateSelectionButton();
    }

    private void updateSelectionButton() {
        selectNext.setEnabled(mode == Mode.SELECT && ink.viewport() != null
                && !ink.viewport().selectedArea().isEmpty());
    }

    private void updateMinimap(boolean drawing) {
        boolean visible = drawing && showMinimap && ink.board() != null;
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (minimap.getVisibility() != visibility) {
            minimap.setVisibility(visibility);
            minimapParams.flags = visible ? DRAWING_FLAGS
                    : DRAWING_FLAGS | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            windows.updateViewLayout(minimap, minimapParams);
        }
    }

    private boolean canNavigateBoard() {
        return !ink.isDrawing() && (booxPen == null || !booxPen.isStrokeInProgress());
    }

    private void releaseIdlePenPreview() {
        if (booxPen != null) {
            booxPen.releaseIdlePreview();
        }
    }

    private boolean prepareBoardNavigation() {
        if (!canNavigateBoard()) {
            return false;
        }
        releaseIdlePenPreview();
        return true;
    }

    private void navigateBoard(Runnable action) {
        if (ink.viewport() != null && prepareBoardNavigation()) {
            action.run();
            setInkVisible(true);
        }
    }

    private void openBoards() {
        if (exporting || !dialogs.isEmpty()) {
            return;
        }
        long folder = BoardStore.ROOT;
        if (ink.board() != null) {
            try {
                BoardStore.Entry entry = boardStore.find(ink.board().entry.id);
                if (entry != null) {
                    folder = entry.parent;
                }
            } catch (SQLException error) {
                storageError(error);
            }
        }
        new BoardPicker(themed, localized, boardStore, folder, this::showDialog, this::selectBoard,
                id -> ink.board() == null || ink.board().entry.id != id || selectBoard(null),
                entry -> {
                    if (entry != null && ink.board() != null && entry.id == ink.board().entry.id) {
                        ink.board().entry = entry;
                        updateBoardTools();
                    }
                }).show();
    }

    private boolean selectBoard(BoardStore.Entry entry) {
        ink.endStroke();
        if (!saveBoard(true)) {
            return false;
        }
        try {
            ink.setBoard(entry == null ? null : new BoardSession(boardStore, entry));
            minimap.boardChanged();
            setMode(mode == Mode.DRAW_AND_USE ? Mode.DRAW_AND_USE : Mode.DRAW);
            return true;
        } catch (SQLException | IllegalArgumentException error) {
            storageError(error);
            return false;
        }
    }

    private boolean saveBoard(boolean includeViewport) {
        if (ink.board() == null) {
            return true;
        }
        try {
            ink.board().save();
            if (includeViewport && ink.getWidth() > 0) {
                ink.board().saveViewport(ink.viewport().position());
            }
            if (boardSaveTiming.hasCallbacks(autosaveBoard)) {
                boardSaveTiming.removeCallbacks(autosaveBoard);
                minimap.boardChanged();
            }
            return true;
        } catch (SQLException error) {
            storageError(error);
            return false;
        }
    }

    private void autosaveBoardInk() {
        minimap.boardChanged();
        saveBoard(false);
    }

    private void requestClear() {
        if (ink.board() == null) {
            clearInk();
        } else {
            showDialog(new AlertDialog.Builder(themed)
                    .setTitle(localized.getText(R.string.clear_board))
                    .setMessage(localized.getText(R.string.clear_board_confirm))
                    .setNegativeButton(localized.getText(R.string.cancel), null)
                    .setPositiveButton(localized.getText(R.string.clear_board),
                            (dialog, button) -> clearInk()).create());
        }
    }

    private void clearInk() {
        if (booxEnabled) {
            booxPen.stop();
            scheduleBooxPen();
        }
        try {
            ink.clear();
            minimap.boardChanged();
        } catch (SQLException error) {
            storageError(error);
        }
    }

    private void chooseExport() {
        showDialog(new AlertDialog.Builder(themed)
                .setTitle(localized.getText(R.string.export))
                .setItems(new CharSequence[]{localized.getText(R.string.export_whole),
                        localized.getText(R.string.export_area)}, (dialog, choice) -> {
                    if (choice == 0) {
                        chooseExportFormat(new Rect(0, 0, BoardSession.SIZE, BoardSession.SIZE));
                    } else {
                        modeBeforeSelection = mode;
                        setMode(Mode.SELECT);
                    }
                }).create());
    }

    private void chooseExportFormat(Rect area) {
        if (!area.isEmpty()) {
            showDialog(new AlertDialog.Builder(themed)
                    .setTitle(localized.getText(R.string.export_format))
                    .setItems(new CharSequence[]{localized.getText(R.string.format_pdf),
                            localized.getText(R.string.format_png)}, (dialog, index) ->
                            startExport(area, index == 0 ? BoardExport.Format.PDF : BoardExport.Format.PNG))
                    .create());
        }
    }

    private void startExport(Rect area, BoardExport.Format format) {
        ink.endStroke();
        if (!saveBoard(true)) {
            return;
        }
        exporting = true;
        toolbar.setVisibility(View.GONE);
        if (mode == Mode.SELECT) {
            setMode(modeBeforeSelection);
        } else {
            updateCanvas();
        }
        try {
            startActivity(BoardExportActivity.request(this, ink.board().entry, area, format));
        } catch (RuntimeException error) {
            Log.e("Lernstift", "Could not open export picker", error);
            exporting = false;
            toolbar.setVisibility(View.VISIBLE);
            updateCanvas();
            Toast.makeText(this, localized.getText(R.string.export_failed), Toast.LENGTH_LONG).show();
        }
    }

    private void showDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> {
            dialogs.remove(dialog);
            if (!stopping) {
                updateCanvas();
            }
        });
        updateCanvas();
        try {
            dialog.show();
        } catch (WindowManager.BadTokenException | SecurityException error) {
            dialogs.remove(dialog);
            updateCanvas();
            Toast.makeText(this, localized.getText(R.string.overlay_unavailable), Toast.LENGTH_LONG).show();
        }
    }

    private void storageError(RuntimeException error) {
        Log.e("Lernstift", "Could not read or write board", error);
        Toast.makeText(this, localized.getText(R.string.board_storage_error), Toast.LENGTH_LONG).show();
    }

    private WindowManager.LayoutParams overlayParams(int width, int height) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                DRAWING_FLAGS, PixelFormat.TRANSLUCENT);
    }

    private ImageButton addButton(int icon, int label, View.OnClickListener listener) {
        ImageButton button = makeButton(icon, label, listener);
        toolbarButtons.add(button);
        return button;
    }

    private ImageButton makeButton(int icon, int label, View.OnClickListener listener) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageTintList(BUTTON_ICON);
        labelButton(button, label);
        GradientDrawable background = new GradientDrawable();
        background.setColor(BUTTON_BACKGROUND);
        background.setCornerRadius(dp(6));
        button.setBackground(background);
        button.setPadding(0, 0, 0, 0);
        if (listener != null) {
            button.setOnClickListener(listener);
        }
        return button;
    }

    private void labelButton(ImageButton button, int label) {
        button.setTag(label);
        CharSequence text = localized.getText(label);
        button.setContentDescription(text);
        button.setTooltipText(text);
    }

    private void updateLanguage() {
        localized = AppLanguage.localized(this);
        if (toolbarAdded) {
            for (ImageButton button : toolbarButtons) {
                labelButton(button, (int) button.getTag());
            }
            for (ImageButton button : boardButtons) {
                labelButton(button, (int) button.getTag());
            }
            minimap.setContentDescription(localized.getText(R.string.minimap));
            updateBoardTools();
            updatePatternButton();
            selectionHint.setText(localized.getText(R.string.area_hint));
            selectCancel.setText(localized.getText(R.string.cancel));
            selectNext.setText(localized.getText(R.string.next));
            penSettings.updateLanguage(localized);
            eraserSettings.updateLanguage(localized);
            showNotification();
        }
    }

    private void showNotification() {
        int type = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
        startForeground(1, createNotification(), type);
    }

    private Notification createNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, localized.getText(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(localized.getText(R.string.notification_title))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        null, localized.getText(R.string.notification_close), stop).build())
                .build();
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}
