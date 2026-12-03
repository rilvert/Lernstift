package de.lernstift;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.pdf.PdfDocument;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

final class BoardExport {
    private static final int PDF_LONG_EDGE = 842;

    enum Format {
        PNG("image/png", ".png"), PDF("application/pdf", ".pdf");

        final String mime;
        final String extension;

        Format(String mime, String extension) {
            this.mime = mime;
            this.extension = extension;
        }
    }

    private BoardExport() {
    }

    static void write(OutputStream output, Format format, Rect area, List<BoardStroke> strokes)
            throws IOException {
        InkLayer layer = BoardSession.render(strokes);
        if (format == Format.PDF) {
            writePdf(output, area, layer);
        } else {
            writePng(output, area, layer);
        }
    }

    private static void writePdf(OutputStream output, Rect area, InkLayer layer)
            throws IOException {
        float scale = (float) PDF_LONG_EDGE / Math.max(area.width(), area.height());
        int width = Math.max(1, Math.round(area.width() * scale));
        int height = Math.max(1, Math.round(area.height() * scale));
        PdfDocument pdf = new PdfDocument();
        try {
            PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(width, height, 1).create());
            try {
                Canvas canvas = page.getCanvas();
                canvas.scale((float) width / area.width(), (float) height / area.height());
                draw(canvas, area, layer);
            } finally {
                pdf.finishPage(page);
            }
            pdf.writeTo(output);
        } finally {
            pdf.close();
        }
    }

    private static void writePng(OutputStream output, Rect area, InkLayer layer)
            throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888);
        try {
            draw(new Canvas(bitmap), area, layer);
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Could not encode board as PNG");
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static void draw(Canvas canvas, Rect area, InkLayer layer) {
        canvas.drawColor(Color.WHITE);
        canvas.translate(-area.left, -area.top);
        canvas.clipRect(area);
        layer.draw(canvas, area);
    }
}
