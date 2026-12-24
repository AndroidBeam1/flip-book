package com.melinda.flipbook;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    static final int REQ_PDF = 1, REQ_PHOTOS = 2, REQ_CAMERA = 3;
    final List<Bitmap> pages = new ArrayList<>();
    final List<File> scanned = new ArrayList<>();
    BookView book;
    TextView label;
    int index = 0;
    boolean playing = false;
    final Handler handler = new Handler();
    File cameraFile;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(43, 32, 24));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(btn("Google Book", v -> loadBuiltIn()));
        bar.addView(btn("Open PDF", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("application/pdf"); i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_PDF);
        }));
        bar.addView(btn("Scan Pages", v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, REQ_PHOTOS);
        }));
        bar.addView(btn("Camera", v -> camera()));
        root.addView(bar);

        book = new BookView();
        root.addView(book, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar2 = new LinearLayout(this);
        bar2.setOrientation(LinearLayout.HORIZONTAL);
        bar2.addView(btn("◀ Prev", v -> flipTo(index - 1)));
        label = new TextView(this);
        label.setTextColor(Color.WHITE); label.setTextSize(17);
        label.setGravity(android.view.Gravity.CENTER);
        bar2.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        bar2.addView(btn("▶ Flip Video", v -> togglePlay()));
        bar2.addView(btn("Next ▶", v -> flipTo(index + 1)));
        root.addView(bar2);
        setContentView(root);
        loadBuiltIn();
    }

    Button btn(String t, View.OnClickListener l) {
        Button b = new Button(this); b.setText(t); b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        return b;
    }

    void camera() {
        try {
            cameraFile = new File(getCacheDir(), "scan-" + System.currentTimeMillis() + ".jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", cameraFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(i, REQ_CAMERA);
        } catch (Exception e) { toast("Camera could not open"); }
    }

    void loadBuiltIn() {
        pages.clear(); scanned.clear();
        try {
            String[] names = getAssets().list("book");
            java.util.Arrays.sort(names);
            for (String n : names) {
                try (InputStream in = getAssets().open("book/" + n)) {
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
                    byte[] jpg = android.util.Base64.decode(bos.toByteArray(), android.util.Base64.DEFAULT);
                    pages.add(BitmapFactory.decodeByteArray(jpg, 0, jpg.length));
                }
            }
        } catch (Exception e) { toast("Book failed to load"); }
        index = 0; refresh();
    }

    void loadPdf(Uri uri) {
        try {
            File f = new File(getCacheDir(), "book.pdf");
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[65536]; int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            pages.clear(); scanned.clear();
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer = new PdfRenderer(fd)) {
                for (int i = 0; i < renderer.getPageCount(); i++) {
                    try (PdfRenderer.Page page = renderer.openPage(i)) {
                        int w = 1100, h = Math.max(1, w * page.getHeight() / page.getWidth());
                        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bmp.eraseColor(Color.WHITE);
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        pages.add(bmp);
                    }
                }
            }
            index = 0; refresh();
            toast(pages.size() + " PDF pages turned into a book");
        } catch (Exception e) { toast("That PDF could not be opened"); }
    }

    void addImage(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            if (bmp != null) pages.add(bmp);
        } catch (Exception e) { /* skip bad image */ }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) return;
        if (req == REQ_PDF && data != null && data.getData() != null) loadPdf(data.getData());
        else if (req == REQ_PHOTOS && data != null) {
            pages.clear(); scanned.clear();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    addImage(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) addImage(data.getData());
            index = 0; refresh();
            toast(pages.size() + " scanned pages in your book");
        } else if (req == REQ_CAMERA && cameraFile != null && cameraFile.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(cameraFile.getAbsolutePath());
            if (bmp != null) {
                if (scanned.isEmpty()) pages.clear();
                scanned.add(cameraFile); pages.add(bmp);
                index = pages.size() - 1; refresh();
                toast("Page scanned. Tap Camera again for the next page.");
            }
        }
    }

    void flipTo(int target) {
        if (pages.isEmpty()) return;
        target = Math.max(0, Math.min(pages.size() - 1, target));
        if (target == index) { refresh(); return; }
        book.startFlip(index, target);
        index = target;
        refresh();
    }

    void togglePlay() {
        playing = !playing;
        if (playing) {
            if (index >= pages.size() - 1) index = 0;
            handler.postDelayed(this::playStep, 350);
        } else handler.removeCallbacksAndMessages(null);
    }

    void playStep() {
        if (!playing) return;
        if (index < pages.size() - 1) {
            flipTo(index + 1);
            handler.postDelayed(this::playStep, 1500);
        } else playing = false;
    }

    void refresh() {
        label.setText(pages.isEmpty() ? "No book" : "Page " + (index + 1) + " of " + pages.size());
        book.invalidate();
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    class BookView extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int from = -1, to = -1;
        long flipStart = 0;
        float downX = 0, drag = 0;
        boolean dragging = false;

        BookView() { super(MainActivity.this); }

        void startFlip(int a, int b) {
            from = a; to = b; flipStart = System.currentTimeMillis();
            postInvalidateOnAnimation();
        }

        RectF pageRect() {
            float pad = 26, w = getWidth() - pad * 2, h = getHeight() - pad * 2;
            Bitmap bmp = pages.get(Math.min(index, pages.size() - 1));
            float scale = Math.min(w / bmp.getWidth(), h / bmp.getHeight());
            float pw = bmp.getWidth() * scale, ph = bmp.getHeight() * scale;
            return new RectF((getWidth() - pw) / 2, (getHeight() - ph) / 2,
                    (getWidth() + pw) / 2, (getHeight() + ph) / 2);
        }

        void drawPage(Canvas c, Bitmap bmp, RectF r, float squeeze, boolean fromLeft) {
            Matrix m = new Matrix();
            float pivotX = fromLeft ? r.left : r.right;
            m.setScale(squeeze, 1f, pivotX, r.centerY());
            // slight vertical bow so it feels like paper, not a flat card
            m.postSkew(0f, (1f - squeeze) * (fromLeft ? 0.06f : -0.06f), pivotX, r.centerY());
            c.save(); c.concat(m);
            c.drawBitmap(bmp, null, r, paint);
            c.restore();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.drawColor(Color.rgb(43, 32, 24));
            if (pages.isEmpty()) return;
            RectF r = pageRect();
            // book cover + page stack edges
            paint.setColor(Color.rgb(90, 55, 35));
            c.drawRoundRect(new RectF(r.left - 14, r.top - 10, r.right + 14, r.bottom + 16), 22, 22, paint);
            paint.setColor(Color.rgb(245, 240, 228));
            c.drawRoundRect(new RectF(r.left - 6, r.top - 4, r.right + 8, r.bottom + 8), 16, 16, paint);

            float t = 1f;
            if (from >= 0 && to >= 0) {
                t = Math.min(1f, (System.currentTimeMillis() - flipStart) / 650f);
                if (t >= 1f) { from = -1; to = -1; }
                else postInvalidateOnAnimation();
            }
            if (dragging) t = Math.min(1f, Math.abs(drag) / (getWidth() * 0.55f));

            if ((from >= 0 || dragging) && t < 1f) {
                boolean forward = dragging ? drag < 0 : to > from;
                int under = dragging ? Math.max(0, Math.min(pages.size() - 1, index + (forward ? 1 : -1))) : to;
                int over = dragging ? index : from;
                drawPage(c, pages.get(under), r, 1f, true);
                float squeeze = (float) Math.abs(Math.cos(t * Math.PI));
                drawPage(c, pages.get(over), r, Math.max(0.04f, squeeze), forward);
                // moving shadow + spine shading
                Paint sh = new Paint();
                float sx = forward ? r.left + r.width() * t : r.right - r.width() * t;
                sh.setShader(new LinearGradient(sx - 90, 0, sx + 90, 0,
                        Color.TRANSPARENT, Color.argb(110, 0, 0, 0), Shader.TileMode.CLAMP));
                c.drawRect(r, sh);
            } else {
                drawPage(c, pages.get(index), r, 1f, true);
            }
            Paint spine = new Paint();
            spine.setShader(new LinearGradient(r.left, 0, r.left + 46, 0,
                    Color.argb(70, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP));
            c.drawRect(r, spine);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); drag = 0; dragging = true; return true;
                case MotionEvent.ACTION_MOVE:
                    drag = e.getX() - downX; invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (Math.abs(drag) > 90) flipTo(index + (drag < 0 ? 1 : -1));
                    else if (Math.abs(drag) < 18)
                        flipTo(index + (e.getX() > getWidth() / 2f ? 1 : -1));
                    drag = 0; invalidate(); return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
