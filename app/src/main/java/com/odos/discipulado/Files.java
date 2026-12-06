package com.odos.discipulado;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.text.StaticLayout;
import android.text.TextPaint;
import org.json.JSONArray;
import org.json.JSONObject;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Generación de PDF, guardado en Descargas y compartir. */
final class Files {
    static String safe(String s) { return s.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", ""); }
    static String dateStr() { return new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date()); }
    static String timeStr() { return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()); }
    static String stampName() { return new SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(new Date()); }

    static String footer(Context c) {
        String n = Store.userName(c), r = Store.userRole(c);
        return "Nombre: " + n + "  ·  Responsabilidad: " + r + "  ·  Fecha: " + dateStr() + "  ·  Hora: " + timeStr();
    }

    // ---- PDF generado desde los datos del formulario (Carta, una sola hoja) ----
    private static final int PW = 612, PH = 792, PM = 30;

    private static final class Pdf {
        android.graphics.Picture pic = new android.graphics.Picture();
        Canvas cv;
        float y;
        float W = PW;
        final Context ctx;
        final FormModel m;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        Pdf(Context c, FormModel m) { this.ctx = c; this.m = m; }

        /** Dibuja todo el formulario en una sola "hoja" larga; devuelve su alto total. */
        float run() throws Exception {
            cv = pic.beginRecording((int) Math.ceil(W), 6000);
            y = header();
            JSONArray secs = m.sections;
            for (int i = 0; i < secs.length(); i++) {
                JSONObject sec = secs.getJSONObject(i);
                section(sec.getString("title"));
                JSONArray fl = sec.getJSONArray("fields");
                java.util.ArrayList<String[]> checks = new java.util.ArrayList<>();
                java.util.ArrayList<String[]> multis = new java.util.ArrayList<>();
                for (int k = 0; k < fl.length(); k++) {
                    JSONObject f = fl.getJSONObject(k);
                    String type = f.optString("type", "text");
                    String val = m.get(f.getString("id"));
                    if (type.equals("check")) { flushMulti(multis); checks.add(new String[]{f.getString("label"), val}); continue; }
                    if (!checks.isEmpty()) { checks(checks); checks.clear(); }
                    if (type.equals("multi")) { multis.add(new String[]{f.getString("label"), val}); continue; }
                    flushMulti(multis);
                    if (type.equals("yn")) yesNo(f.getString("label"), val);
                    else textField(f.getString("label"), val, false);
                }
                flushMulti(multis);
                if (!checks.isEmpty()) checks(checks);
                y += 4;
            }
            float h = y + 6;
            pic.endRecording();
            return h;
        }

        /** Campos de varias líneas: de dos en dos cuando la hoja es ancha (para que todo quepa). */
        void flushMulti(java.util.ArrayList<String[]> l) {
            boolean two = W > PW * 1.25f;
            for (int i = 0; i < l.size(); i += two ? 2 : 1) {
                float gap = 10, cw = two ? (W - 2 * PM - gap) / 2f : W - 2 * PM;
                float h1 = multiBox(PM, cw, l.get(i)[0], l.get(i)[1], false);
                float h2 = 0;
                if (two && i + 1 < l.size()) h2 = multiBox(PM + cw + gap, cw, l.get(i + 1)[0], l.get(i + 1)[1], false);
                float h = Math.max(h1, h2);
                multiBox(PM, cw, l.get(i)[0], l.get(i)[1], true, h - 12);
                if (two && i + 1 < l.size()) multiBox(PM + cw + gap, cw, l.get(i + 1)[0], l.get(i + 1)[1], true, h - 12);
                y += h + 6;
            }
            l.clear();
        }

        float multiBox(float x, float w, String label, String val, boolean draw) { return multiBox(x, w, label, val, draw, 0); }

        float multiBox(float x, float w, String label, String val, boolean draw, float forceH) {
            String v = val.isEmpty() ? " " : val;
            StaticLayout sl = layout(v, w - 10, 10.5f);
            float h = Math.max(30, sl.getHeight() + 10);
            if (forceH > 0) h = forceH;
            float total = 12 + h;
            if (!draw) return total;
            tp.setColor(0xFF55627F);
            tp.setFakeBoldText(true);
            tp.setTextSize(9.5f);
            cv.drawText(label, x, y + 9, tp);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.8f);
            p.setColor(0xFFB8C3DC);
            cv.drawRoundRect(new RectF(x, y + 12, x + w, y + 12 + h), 6, 6, p);
            cv.save();
            cv.translate(x + 5, y + 17);
            sl.draw(cv);
            cv.restore();
            return total;
        }

        float header() {
            p.setStyle(Paint.Style.FILL);
            p.setColor(m.color);
            cv.drawRect(0, 0, W, 96, p);
            boolean light = Theme.lightColor(m.color);
            int on = light ? 0xFF22305E : 0xFFFFFFFF;
            tp.setColor(on);
            tp.setFakeBoldText(true);
            tp.setTextSize(26);
            cv.drawText(m.title, PM, 44, tp);
            tp.setFakeBoldText(false);
            tp.setTextSize(13);
            cv.drawText(m.subtitle, PM, 66, tp);
            try (InputStream in = ctx.getAssets().open("img/iglesia.png")) {
                Bitmap b = BitmapFactory.decodeStream(in);
                if (b != null) {
                    cv.drawBitmap(b, null, new RectF(W - PM - 54, 14, W - PM - 4, 84), new Paint(Paint.FILTER_BITMAP_FLAG));
                }
            } catch (Exception ignored) { }
            tp.setColor(0xFF22305E);
            tp.setTextSize(10);
            tp.setFakeBoldText(true);
            cv.drawText("Iglesia Apostólica de la Fe en Cristo Jesús A.R.", PM, 118, tp);
            tp.setFakeBoldText(false);
            float yy = 118;
            String per = m.periodLabel();
            String line = (per.isEmpty() ? "" : (m.period.equals("serie") ? "Serie: " + m.quarter : "Cuatrimestre: " + per.replace(" cuatrimestre", "")))
                    + (m.year > 0 ? (per.isEmpty() ? "" : "     ") + "Año: " + m.year : "");
            if (!line.isEmpty()) { tp.setTextSize(12); tp.setFakeBoldText(true); cv.drawText(line, PM, yy + 20, tp); yy += 20; tp.setFakeBoldText(false); }
            return yy + 16;
        }

        void footer(Canvas pc) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.6f);
            p.setColor(0xFFBBBBBB);
            pc.drawLine(PM, PH - 34, PW - PM, PH - 34, p);
            tp.setColor(0xFF444444);
            tp.setFakeBoldText(false);
            float sz = 9;
            String ft = Files.footer(ctx);
            tp.setTextSize(sz);
            while (tp.measureText(ft) > PW - 2 * PM && sz > 5) { sz -= 0.5f; tp.setTextSize(sz); }
            pc.drawText(ft, PM, PH - 20, tp);
        }

        void ensure(float h) { }

        void section(String title) {
            ensure(60);
            p.setStyle(Paint.Style.FILL);
            int tc = (0x2E << 24) | (m.color & 0xFFFFFF);
            p.setColor(tc);
            cv.drawRoundRect(new RectF(PM, y, W - PM, y + 24), 8, 8, p);
            p.setColor(m.color);
            cv.drawRect(PM, y + 3, PM + 4, y + 21, p);
            tp.setColor(0xFF22305E);
            tp.setFakeBoldText(true);
            tp.setTextSize(12.5f);
            cv.drawText(title, PM + 12, y + 16.5f, tp);
            tp.setFakeBoldText(false);
            y += 29;
        }

        StaticLayout layout(String text, float width, float size) {
            tp.setTextSize(size);
            tp.setColor(0xFF0B2A6F);
            tp.setFakeBoldText(false);
            return StaticLayout.Builder.obtain(text, 0, text.length(), tp, (int) width).build();
        }

        void textField(String label, String val, boolean multi) {
                        float vw = W - 2 * PM - (multi ? 0 : 156);
            tp.setColor(0xFF55627F);
            tp.setFakeBoldText(true);
            tp.setTextSize(10);
            if (multi) {
                ensure(60);
                cv.drawText(label, PM, y + 10, tp);
                y += 15;
                String v = val.isEmpty() ? " " : val;
                StaticLayout sl = layout(v, vw - 12, 11);
                float h = Math.max(36, sl.getHeight() + 12);
                ensure(h + 8);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.8f);
                p.setColor(0xFFB8C3DC);
                cv.drawRoundRect(new RectF(PM, y, W - PM, y + h), 6, 6, p);
                cv.save();
                cv.translate(PM + 6, y + 6);
                sl.draw(cv);
                cv.restore();
                y += h + 10;
            } else {
                String v = val.isEmpty() ? " " : val;
                StaticLayout sl = layout(v, vw, 11);
                float h = Math.max(20, sl.getHeight() + 6);
                ensure(h + 6);
                tp.setColor(0xFF55627F);
                tp.setFakeBoldText(true);
                tp.setTextSize(10);
                cv.drawText(label.toUpperCase(Locale.ROOT) + ":", PM, y + 14, tp);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.8f);
                p.setColor(0xFF9AA7C4);
                cv.drawLine(PM + 156, y + h, W - PM, y + h, p);
                cv.save();
                cv.translate(PM + 158, y + 2);
                sl.draw(cv);
                cv.restore();
                y += h + 6;
            }
        }

        void box(float x, float yy, boolean on) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f);
            p.setColor(0xFF22305E);
            cv.drawRect(x, yy, x + 12, yy + 12, p);
            if (on) {
                p.setStrokeWidth(2f);
                p.setColor(m.color == 0xFFF5B800 ? 0xFF22305E : m.color);
                cv.drawLine(x + 2, yy + 2, x + 10, yy + 10, p);
                cv.drawLine(x + 10, yy + 2, x + 2, yy + 10, p);
            }
        }

        void yesNo(String label, String val) {
            ensure(24);
            tp.setColor(0xFF22305E);
            tp.setFakeBoldText(false);
            tp.setTextSize(11);
            cv.drawText(label, PM, y + 11, tp);
            float x = W - PM - 120;
            box(x, y, "Sí".equals(val));
            cv.drawText("Sí", x + 18, y + 11, tp);
            box(x + 60, y, "No".equals(val));
            cv.drawText("No", x + 78, y + 11, tp);
            y += 19;
        }

        void checks(java.util.List<String[]> items) {
            float colW = (W - 2 * PM) / 3f;
            for (int i = 0; i < items.size(); i += 3) {
                ensure(24);
                for (int j = 0; j < 3 && i + j < items.size(); j++) {
                    float x = PM + j * colW;
                    box(x, y, "1".equals(items.get(i + j)[1]));
                    tp.setColor(0xFF22305E);
                    tp.setFakeBoldText(false);
                    tp.setTextSize(11);
                    cv.drawText(items.get(i + j)[0], x + 18, y + 11, tp);
                }
                y += 19;
            }
        }
    }

    static byte[] formPdf(Context c, FormModel m) throws Exception {
        Pdf d = new Pdf(c, m);
        float h = d.run();
        float avail = PH - 44;
        if (h > avail) {
            float lo = avail / h, hi = 1f;
            for (int i = 0; i < 9; i++) {
                float mid = (lo + hi) / 2f;
                Pdf t = new Pdf(c, m);
                t.W = PW / mid;
                if (t.run() * mid <= avail) lo = mid; else hi = mid;
            }
            d = new Pdf(c, m);
            d.W = PW / lo;
            d.run();
        }
        PdfDocument doc = new PdfDocument();
        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(PW, PH, 1).create());
        Canvas pc = page.getCanvas();
        pc.drawColor(0xFFFFFFFF);
        pc.save();
        pc.scale(PW / d.W, PW / d.W);
        pc.drawPicture(d.pic);
        pc.restore();
        d.footer(pc);
        doc.finishPage(page);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        doc.writeTo(bo);
        doc.close();
        return bo.toByteArray();
    }


    /** Guarda en la carpeta Descargas del teléfono. */
    static Uri saveToDownloads(Context c, String name, String mime, byte[] data) throws Exception {
        ContentValues cvv = new ContentValues();
        cvv.put(MediaStore.Downloads.DISPLAY_NAME, name);
        cvv.put(MediaStore.Downloads.MIME_TYPE, mime);
        cvv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cvv);
        if (u == null) throw new Exception("No se pudo crear el archivo");
        OutputStream os = c.getContentResolver().openOutputStream(u);
        os.write(data);
        os.close();
        return u;
    }

    static void share(Activity a, String name, String mime, byte[] data, String title) throws Exception {
        File dir = new File(a.getCacheDir(), "share");
        dir.mkdirs();
        File f = new File(dir, name);
        FileOutputStream fo = new FileOutputStream(f);
        fo.write(data);
        fo.close();
        Uri u = FileProvider.getUriForFile(a, "com.odos.discipulado.files", f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, u);
        i.putExtra(Intent.EXTRA_SUBJECT, title);
        i.putExtra(Intent.EXTRA_TEXT, footer(a));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, "Compartir"));
    }

    /** Abre el diálogo de impresión del sistema con el PDF. */
    static void print(Activity a, final String name, final byte[] data) {
        try {
            android.print.PrintManager pm = (android.print.PrintManager) a.getSystemService(Context.PRINT_SERVICE);
            pm.print(name, new android.print.PrintDocumentAdapter() {
                @Override public void onLayout(android.print.PrintAttributes o, android.print.PrintAttributes n,
                                               android.os.CancellationSignal c, LayoutResultCallback cb, android.os.Bundle b) {
                    if (c.isCanceled()) { cb.onLayoutCancelled(); return; }
                    cb.onLayoutFinished(new android.print.PrintDocumentInfo.Builder(name)
                            .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(android.print.PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(), true);
                }
                @Override public void onWrite(android.print.PageRange[] pages, android.os.ParcelFileDescriptor dest,
                                              android.os.CancellationSignal c, WriteResultCallback cb) {
                    try {
                        OutputStream os = new FileOutputStream(dest.getFileDescriptor());
                        os.write(data);
                        os.flush();
                        cb.onWriteFinished(new android.print.PageRange[]{android.print.PageRange.ALL_PAGES});
                    } catch (Exception e) { cb.onWriteFailed(e.getMessage()); }
                }
            }, null);
        } catch (Exception e) {
            android.widget.Toast.makeText(a, "No se pudo abrir la impresión.", android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
