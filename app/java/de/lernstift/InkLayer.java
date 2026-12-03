package de.lernstift;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class InkLayer {
    // Keep texture uploads local to the parts of the overlay touched by a stroke.
    private static final int TILE_SIZE = 256;

    enum Tool { PEN, PIXEL_ERASER, STROKE_ERASER }

    static final class Stroke {
        final Paint paint;
        final Tool tool;
        final Set<Tile> tiles;
        boolean deleted;

        Stroke(Paint paint, Tool tool) {
            this.paint = new Paint(paint);
            this.tool = tool;
            tiles = tool == Tool.PEN ? new HashSet<>() : null;
        }
    }

    private Tile[][] tiles = new Tile[0][0];
    private int width;
    private int height;
    private Bitmap hitBitmap;
    private Canvas hitCanvas;
    private int[] hitPixels;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    boolean isReady() {
        return tiles.length != 0;
    }

    void clear() {
        for (Tile[] row : tiles) {
            Arrays.fill(row, null);
        }
    }

    void expandTo(int viewWidth, int viewHeight) {
        if (viewWidth <= 0 || viewHeight <= 0 || (viewWidth <= width && viewHeight <= height)) {
            return;
        }
        width = Math.max(viewWidth, width);
        height = Math.max(viewHeight, height);
        int columns = tileCount(width);
        int rows = tileCount(height);
        if (tiles.length == rows && tiles[0].length == columns) {
            return;
        }
        Tile[][] expanded = new Tile[rows][columns];
        for (int row = 0; row < tiles.length; row++) {
            System.arraycopy(tiles[row], 0, expanded[row], 0, tiles[row].length);
        }
        tiles = expanded;
    }

    void draw(Canvas canvas, int viewWidth, int viewHeight) {
        drawTiles(canvas, 0, 0, viewWidth, viewHeight, null);
    }

    void draw(Canvas canvas, Rect area) {
        drawTiles(canvas, area.left, area.top, area.right, area.bottom, bitmapPaint);
    }

    Rect contentBounds() {
        Rect bounds = new Rect();
        int[] pixels = null;
        for (Tile[] row : tiles) {
            for (Tile tile : row) {
                if (tile != null) {
                    if (pixels == null) {
                        pixels = new int[TILE_SIZE * TILE_SIZE];
                    }
                    tile.includeContent(bounds, pixels);
                }
            }
        }
        return bounds;
    }

    private void drawTiles(Canvas canvas, int left, int top, int right, int bottom, Paint paint) {
        for (int row = Math.max(0, top / TILE_SIZE);
                row < Math.min(tiles.length, tileCount(bottom)); row++) {
            for (int column = Math.max(0, left / TILE_SIZE);
                    column < Math.min(tiles[row].length, tileCount(right)); column++) {
                Tile tile = tiles[row][column];
                if (tile != null) {
                    canvas.drawBitmap(tile.bitmap, tile.x, tile.y, paint);
                }
            }
        }
    }

    boolean apply(Stroke stroke, float fromX, float fromY, float toX, float toY) {
        return apply(stroke, fromX, fromY, toX, toY, null);
    }

    boolean apply(Stroke stroke, float fromX, float fromY, float toX, float toY, Rect dirty) {
        Segment segment = new Segment(stroke, fromX, fromY, toX, toY, width, height);
        Rect bounds = segment.bounds;
        if (!bounds.intersect(0, 0, width, height)) {
            return false;
        }

        boolean strokeEraser = stroke.tool == Tool.STROKE_ERASER;
        Set<Stroke> hits = strokeEraser ? new HashSet<>() : null;
        boolean changed = false;
        for (int row = bounds.top / TILE_SIZE; row <= (bounds.bottom - 1) / TILE_SIZE; row++) {
            for (int column = bounds.left / TILE_SIZE; column <= (bounds.right - 1) / TILE_SIZE; column++) {
                Tile tile = tiles[row][column];
                if (tile == null) {
                    if (stroke.tool != Tool.PEN) {
                        continue;
                    }
                    tile = new Tile(column * TILE_SIZE, row * TILE_SIZE);
                    tiles[row][column] = tile;
                }
                if (strokeEraser) {
                    findHits(tile, segment, hits);
                } else {
                    tile.add(segment);
                    changed = true;
                }
            }
        }
        if (strokeEraser && !hits.isEmpty()) {
            delete(hits, dirty);
            return true;
        }
        if (changed && dirty != null) {
            dirty.union(bounds);
        }
        return changed;
    }

    private void findHits(Tile tile, Segment sweep, Set<Stroke> hits) {
        Set<Stroke> checkedPixels = new HashSet<>();
        for (Segment segment : tile.segments) {
            Stroke stroke = segment.stroke;
            if (stroke.tool == Tool.PEN && !hits.contains(stroke) && Rect.intersects(segment.bounds, sweep.bounds)
                    && checkedPixels.add(stroke) && touchesRemainingPixels(tile, stroke, sweep)) {
                hits.add(stroke);
            }
        }
    }

    // Pixel erasures can leave gaps in a stroke. Test its remaining ink in this tile.
    private boolean touchesRemainingPixels(Tile tile, Stroke stroke, Segment sweep) {
        Rect bounds = new Rect(sweep.bounds);
        if (!bounds.intersect(tile.x, tile.y, tile.x + TILE_SIZE, tile.y + TILE_SIZE)) {
            return false;
        }
        if (hitBitmap == null) {
            hitBitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888);
            hitCanvas = new Canvas(hitBitmap);
            hitPixels = new int[TILE_SIZE * TILE_SIZE];
        }
        hitBitmap.eraseColor(Color.TRANSPARENT);
        for (Segment segment : tile.segments) {
            if ((segment.stroke == stroke || segment.stroke.tool == Tool.PIXEL_ERASER)
                    && Rect.intersects(segment.bounds, bounds)) {
                segment.draw(hitCanvas, tile);
            }
        }
        int width = bounds.width();
        hitBitmap.getPixels(hitPixels, 0, width, bounds.left - tile.x, bounds.top - tile.y,
                width, bounds.height());
        for (int y = bounds.top; y < bounds.bottom; y++) {
            for (int x = bounds.left; x < bounds.right; x++) {
                int pixel = hitPixels[(y - bounds.top) * width + x - bounds.left];
                if ((pixel >>> 24) != 0 && sweep.distanceSquared(x + 0.5f, y + 0.5f)
                        <= sweep.radius * sweep.radius) {
                    return true;
                }
            }
        }
        return false;
    }

    private void delete(Set<Stroke> hits, Rect dirty) {
        Set<Tile> affected = new HashSet<>();
        for (Stroke stroke : hits) {
            stroke.deleted = true;
            affected.addAll(stroke.tiles);
            stroke.tiles.clear();
        }
        for (Tile tile : affected) {
            tile.redraw();
            if (dirty != null) {
                dirty.union(tile.x, tile.y, Math.min(tile.x + TILE_SIZE, width),
                        Math.min(tile.y + TILE_SIZE, height));
            }
        }
    }

    private static int tileCount(int size) {
        return (size + TILE_SIZE - 1) / TILE_SIZE;
    }

    private static final class Tile {
        final int x;
        final int y;
        final Bitmap bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888);
        final Canvas canvas;
        final List<Segment> segments = new ArrayList<>();

        Tile(int x, int y) {
            this.x = x;
            this.y = y;
            bitmap.setDensity(Bitmap.DENSITY_NONE);
            canvas = new Canvas(bitmap);
        }

        void add(Segment segment) {
            segments.add(segment);
            if (segment.stroke.tool == Tool.PEN) {
                segment.stroke.tiles.add(this);
            }
            segment.draw(canvas, this);
        }

        void redraw() {
            segments.removeIf(segment -> segment.stroke.deleted);
            bitmap.eraseColor(Color.TRANSPARENT);
            for (Segment segment : segments) {
                segment.draw(canvas, this);
            }
        }

        void includeContent(Rect bounds, int[] pixels) {
            bitmap.getPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE);
            int left = TILE_SIZE;
            int right = 0;
            int top = TILE_SIZE;
            int bottom = 0;
            for (int row = 0; row < TILE_SIZE; row++) {
                for (int column = 0; column < TILE_SIZE; column++) {
                    if ((pixels[row * TILE_SIZE + column] >>> 24) != 0) {
                        left = Math.min(left, column);
                        right = Math.max(right, column + 1);
                        top = Math.min(top, row);
                        bottom = row + 1;
                    }
                }
            }
            if (bottom > top) {
                bounds.union(x + left, y + top, x + right, y + bottom);
            }
        }
    }

    private static final class Segment {
        final Stroke stroke;
        final float fromX;
        final float fromY;
        final float toX;
        final float toY;
        final float radius;
        final int clipWidth;
        final int clipHeight;
        final Rect bounds;

        Segment(Stroke stroke, float fromX, float fromY, float toX, float toY, int width, int height) {
            this.stroke = stroke;
            this.fromX = fromX;
            this.fromY = fromY;
            this.toX = toX;
            this.toY = toY;
            radius = stroke.paint.getStrokeWidth() / 2f;
            clipWidth = width;
            clipHeight = height;
            float padding = radius + 1f;
            bounds = new Rect(
                    (int) Math.floor(Math.min(fromX, toX) - padding),
                    (int) Math.floor(Math.min(fromY, toY) - padding),
                    (int) Math.ceil(Math.max(fromX, toX) + padding),
                    (int) Math.ceil(Math.max(fromY, toY) + padding));
        }

        void draw(Canvas canvas, Tile tile) {
            boolean atEdge = tile.x + TILE_SIZE > clipWidth || tile.y + TILE_SIZE > clipHeight;
            if (atEdge) {
                canvas.save();
                canvas.clipRect(0, 0, clipWidth - tile.x, clipHeight - tile.y);
            }
            if (fromX == toX && fromY == toY) {
                canvas.drawCircle(fromX - tile.x, fromY - tile.y, radius, stroke.paint);
            } else {
                canvas.drawLine(fromX - tile.x, fromY - tile.y, toX - tile.x, toY - tile.y, stroke.paint);
            }
            if (atEdge) {
                canvas.restore();
            }
        }

        float distanceSquared(float x, float y) {
            float dx = toX - fromX;
            float dy = toY - fromY;
            float length = dx * dx + dy * dy;
            if (length > 0) {
                float t = ((x - fromX) * dx + (y - fromY) * dy) / length;
                t = Math.max(0, Math.min(1, t));
                x -= t * dx;
                y -= t * dy;
            }
            x -= fromX;
            y -= fromY;
            return x * x + y * y;
        }
    }
}
