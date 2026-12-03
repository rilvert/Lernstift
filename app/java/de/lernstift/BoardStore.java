package de.lernstift;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class BoardStore extends SQLiteOpenHelper {
    static final long ROOT = 0;
    private static final String[] ENTRY_COLUMNS = {"id", "parent", "name", "folder"};

    static final class Entry {
        final long id;
        final long parent;
        final String name;
        final boolean folder;

        Entry(Cursor row) {
            id = row.getLong(0);
            parent = row.getLong(1);
            name = row.getString(2);
            folder = row.getInt(3) != 0;
        }
    }

    static final class Marker {
        final long id;
        final String name;
        final float x;
        final float y;
        final float zoom;

        Marker(long id, String name, float x, float y, float zoom) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.zoom = zoom;
        }
    }

    BoardStore(Context context) {
        super(context.getApplicationContext(), "boards.db", null, 3);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "parent INTEGER REFERENCES entries(id) ON DELETE RESTRICT, "
                + "name TEXT NOT NULL, folder INTEGER NOT NULL, center_x REAL, center_y REAL, zoom REAL)");
        db.execSQL("CREATE INDEX entries_by_parent ON entries(parent)");
        db.execSQL("CREATE TABLE strokes (id INTEGER PRIMARY KEY, "
                + "board INTEGER NOT NULL REFERENCES entries(id) ON DELETE CASCADE, "
                + "points BLOB NOT NULL, tool INTEGER NOT NULL, color INTEGER NOT NULL, width REAL NOT NULL)");
        db.execSQL("CREATE INDEX strokes_by_board ON strokes(board)");
        createMarkers(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // Version 1 stored only black pen strokes of this width.
            db.execSQL("ALTER TABLE strokes ADD COLUMN tool INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE strokes ADD COLUMN color INTEGER NOT NULL DEFAULT -16777216");
            db.execSQL("ALTER TABLE strokes ADD COLUMN width REAL NOT NULL DEFAULT "
                    + BoardStroke.ORIGINAL_WIDTH);
        }
        if (oldVersion < 3) {
            createMarkers(db);
        }
    }

    private static void createMarkers(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE markers (id INTEGER PRIMARY KEY, "
                + "board INTEGER NOT NULL REFERENCES entries(id) ON DELETE CASCADE, "
                + "name TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, zoom REAL NOT NULL)");
        db.execSQL("CREATE INDEX markers_by_board ON markers(board)");
    }

    List<Marker> loadMarkers(long board) {
        List<Marker> markers = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query("markers",
                new String[]{"id", "name", "x", "y", "zoom"}, "board = ?", byId(board), null, null, "id")) {
            while (rows.moveToNext()) {
                markers.add(new Marker(rows.getLong(0), rows.getString(1),
                        rows.getFloat(2), rows.getFloat(3), rows.getFloat(4)));
            }
        }
        return markers;
    }

    Marker addMarker(long board, String name, float x, float y, float zoom) {
        ContentValues values = new ContentValues();
        values.put("board", board);
        values.put("name", name);
        values.put("x", x);
        values.put("y", y);
        values.put("zoom", zoom);
        long id = getWritableDatabase().insertOrThrow("markers", null, values);
        return new Marker(id, name, x, y, zoom);
    }

    void deleteMarker(long board, long marker) {
        getWritableDatabase().delete("markers", "board = ? AND id = ?",
                new String[]{Long.toString(board), Long.toString(marker)});
    }

    List<Entry> children(long parent) {
        String where = parent == ROOT ? "parent IS NULL" : "parent = ?";
        String[] args = parent == ROOT ? null : byId(parent);
        List<Entry> entries = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query("entries", ENTRY_COLUMNS, where, args,
                null, null, "folder DESC, name COLLATE NOCASE, id")) {
            while (rows.moveToNext()) {
                entries.add(new Entry(rows));
            }
        }
        return entries;
    }

    Entry find(long id) {
        try (Cursor rows = getReadableDatabase().query("entries", ENTRY_COLUMNS, "id = ?",
                byId(id), null, null, null)) {
            return rows.moveToFirst() ? new Entry(rows) : null;
        }
    }

    long create(long parent, String name, boolean folder) {
        ContentValues values = parentValue(parent);
        values.put("name", name);
        values.put("folder", folder);
        return getWritableDatabase().insertOrThrow("entries", null, values);
    }

    void rename(Entry entry, String name) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        getWritableDatabase().update("entries", values, "id = ?", byId(entry.id));
    }

    void move(Entry entry, long parent) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (long ancestor = parent; ancestor != ROOT; ) {
                Entry folder = find(ancestor);
                if (ancestor == entry.id || folder == null || !folder.folder) {
                    throw new SQLException("Invalid destination folder");
                }
                ancestor = folder.parent;
            }
            db.update("entries", parentValue(parent), "id = ?", byId(entry.id));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void delete(Entry entry) {
        getWritableDatabase().delete("entries", "id = ?", byId(entry.id));
    }

    List<BoardStroke> loadStrokes(long board) {
        List<BoardStroke> strokes = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query("strokes",
                new String[]{"points", "tool", "color", "width"}, "board = ?", byId(board), null, null, "id")) {
            while (rows.moveToNext()) {
                strokes.add(BoardStroke.decode(rows.getBlob(0), rows.getInt(1), rows.getInt(2), rows.getFloat(3)));
            }
        }
        return strokes;
    }

    void append(long board, List<BoardStroke> strokes) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("board", board);
            for (BoardStroke stroke : strokes) {
                values.put("points", stroke.encode());
                values.put("tool", stroke.tool.ordinal());
                values.put("color", stroke.color);
                values.put("width", stroke.width);
                db.insertOrThrow("strokes", null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void clear(long board) {
        getWritableDatabase().delete("strokes", "board = ?", byId(board));
    }

    float[] loadViewport(long board) {
        try (Cursor rows = getReadableDatabase().query("entries",
                new String[]{"center_x", "center_y", "zoom"}, "id = ?", byId(board), null, null, null)) {
            return rows.moveToFirst() && !rows.isNull(2)
                    ? new float[]{rows.getFloat(0), rows.getFloat(1), rows.getFloat(2)} : null;
        }
    }

    void saveViewport(long board, float[] viewport) {
        ContentValues values = new ContentValues();
        values.put("center_x", viewport[0]);
        values.put("center_y", viewport[1]);
        values.put("zoom", viewport[2]);
        getWritableDatabase().update("entries", values, "id = ?", byId(board));
    }

    private static String[] byId(long id) {
        return new String[]{Long.toString(id)};
    }

    private static ContentValues parentValue(long parent) {
        ContentValues values = new ContentValues();
        if (parent == ROOT) {
            values.putNull("parent");
        } else {
            values.put("parent", parent);
        }
        return values;
    }
}
