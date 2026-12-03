package de.lernstift;

import java.util.ArrayList;
import java.util.List;

final class BoardSession {
    static final int SIZE = 3200;

    BoardStore.Entry entry;
    final InkLayer layer;
    final float[] savedViewport;
    final List<BoardStore.Marker> markers;
    private final List<BoardStroke> pending = new ArrayList<>();
    private final BoardStore store;

    BoardSession(BoardStore store, BoardStore.Entry entry) {
        this.store = store;
        this.entry = entry;
        savedViewport = store.loadViewport(entry.id);
        layer = render(store.loadStrokes(entry.id));
        markers = store.loadMarkers(entry.id);
    }

    static InkLayer render(List<BoardStroke> strokes) {
        InkLayer layer = new InkLayer();
        layer.expandTo(SIZE, SIZE);
        for (BoardStroke stroke : strokes) {
            stroke.replay(layer);
        }
        return layer;
    }

    void record(BoardStroke stroke) {
        pending.add(stroke);
    }

    void save() {
        if (!pending.isEmpty()) {
            store.append(entry.id, pending);
            pending.clear();
        }
    }

    void saveViewport(float[] viewport) {
        store.saveViewport(entry.id, viewport);
    }

    void addMarker(String name, float x, float y, float zoom) {
        markers.add(store.addMarker(entry.id, name, x, y, zoom));
    }

    void deleteMarker(BoardStore.Marker marker) {
        store.deleteMarker(entry.id, marker.id);
        markers.removeIf(item -> item.id == marker.id);
    }

    void clear() {
        store.clear(entry.id);
        pending.clear();
        layer.clear();
    }
}
