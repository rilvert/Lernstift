package de.lernstift;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.SQLException;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.lernstift.overlay.R;

public final class BoardExportActivity extends Activity {
    private static final String BOARD = "board";
    private static final String AREA = "area";
    private static final String FORMAT = "format";
    private static final String TITLE = "title";
    private static final int EXPORT_DOCUMENT = 1;
    private static final ExecutorService EXPORTS = Executors.newSingleThreadExecutor();

    static Intent request(Context context, BoardStore.Entry entry, Rect area, BoardExport.Format format) {
        return new Intent(context, BoardExportActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(BOARD, entry.id).putExtra(AREA, area).putExtra(FORMAT, format.name())
                .putExtra(TITLE, entry.name.replace('/', '_') + format.extension);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) {
            BoardExport.Format format = BoardExport.Format.valueOf(getIntent().getStringExtra(FORMAT));
            Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(format.mime)
                    .putExtra(Intent.EXTRA_TITLE, getIntent().getStringExtra(TITLE));
            try {
                startActivityForResult(picker, EXPORT_DOCUMENT);
            } catch (ActivityNotFoundException error) {
                toast(R.string.export_failed);
                finish();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent result) {
        super.onActivityResult(requestCode, resultCode, result);
        if (requestCode != EXPORT_DOCUMENT) {
            return;
        }
        Uri uri = result == null ? null : result.getData();
        if (resultCode == RESULT_OK && uri != null) {
            export(uri);
        }
        finish();
    }

    private void export(Uri uri) {
        List<BoardStroke> snapshot;
        try (BoardStore store = new BoardStore(this)) {
            long board = getIntent().getLongExtra(BOARD, BoardStore.ROOT);
            if (store.find(board) == null) {
                toast(R.string.export_failed);
                return;
            }
            snapshot = store.loadStrokes(board);
        } catch (SQLException | IllegalArgumentException error) {
            Log.e("Lernstift", "Could not read the board for export", error);
            toast(R.string.export_failed);
            return;
        }
        Rect area = getIntent().getParcelableExtra(AREA);
        BoardExport.Format format = BoardExport.Format.valueOf(getIntent().getStringExtra(FORMAT));
        Context application = getApplicationContext();
        Context localized = AppLanguage.localized(this);
        String success = localized.getString(R.string.export_saved);
        String failure = localized.getString(R.string.export_failed);
        EXPORTS.execute(() -> {
            String message = success;
            try (OutputStream output = application.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) {
                    throw new IOException("Could not open export destination");
                }
                BoardExport.write(output, format, area, snapshot);
            } catch (IOException | RuntimeException error) {
                Log.e("Lernstift", "Board export failed", error);
                message = failure;
            }
            String status = message;
            runOnUiThread(() -> Toast.makeText(application, status, Toast.LENGTH_LONG).show());
        });
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            sendBroadcast(new Intent(OverlayService.EXPORT_FINISHED).setPackage(getPackageName())
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY));
        }
        super.onDestroy();
    }

    private void toast(int resource) {
        Toast.makeText(this, AppLanguage.localized(this).getText(resource), Toast.LENGTH_LONG).show();
    }
}
