package com.firth.frame;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.firth.frame.data.FramePrefs;
import com.firth.frame.data.LocalPhotoStore;
import com.firth.frame.render.ImageCacheManager;
import com.firth.frame.upload.PhotoUploadServer;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/**
 * Displays a QR code for sending family photos from any phone on the same Wi-Fi.
 * The local HTTP server runs ONLY while this screen is open.
 */
public final class UploadActivity extends Activity {

    private LocalPhotoStore store;
    private PhotoUploadServer server;
    private ImageView qrImage;
    private TextView urlTv;
    private TextView countTv;
    private Button viewNowButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new LocalPhotoStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(getColor(R.color.bg_gallery));
        root.setPadding(dp(56), dp(36), dp(56), dp(36));

        // Left: QR code frame
        LinearLayout qrBox = new LinearLayout(this);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(Gravity.CENTER);
        qrBox.setBackgroundColor(Color.parseColor("#EFECE4"));
        qrBox.setPadding(dp(20), dp(20), dp(20), dp(20));

        ImageView qrImage = new ImageView(this);
        this.qrImage = qrImage;
        qrBox.addView(qrImage, new LinearLayout.LayoutParams(dp(280), dp(280)));
        root.addView(qrBox);

        // Right: Simple instructions + live counter
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.setMarginStart(dp(48));
        root.addView(info, infoLp);

        TextView title = new TextView(this);
        title.setText("Add Photos from Phone");
        title.setTextColor(getColor(R.color.accent_gold));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        title.setTypeface(Typeface.SERIF, Typeface.BOLD);
        info.addView(title);

        TextView steps = new TextView(this);
        steps.setText("1. Make sure your phone is on this same Wi-Fi.\n"
                + "2. Open your phone's Camera and scan the QR code.\n"
                + "3. Tap \"Choose Photos\" to send them to this TV.");
        steps.setTextColor(getColor(R.color.text_primary));
        steps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        steps.setLineSpacing(dp(6), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(0, dp(14), 0, dp(14));
        info.addView(steps, sLp);

        TextView urlTv = new TextView(this);
        this.urlTv = urlTv;
        urlTv.setTextColor(getColor(R.color.text_secondary));
        urlTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        info.addView(urlTv);

        countTv = new TextView(this);
        countTv.setTextColor(getColor(R.color.accent_sage));
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        countTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, dp(16), 0, dp(22));
        info.addView(countTv, cLp);
        updateCountText(store.count());

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        info.addView(btnRow);

        viewNowButton = new Button(this);
        viewNowButton.setText("View Family Photos");
        viewNowButton.setTextColor(Color.parseColor("#181715"));
        viewNowButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        viewNowButton.setTypeface(Typeface.DEFAULT_BOLD);
        viewNowButton.setBackgroundResource(R.drawable.primary_button_bg);
        viewNowButton.setPadding(dp(26), dp(12), dp(26), dp(12));
        boolean hasPhotos = store.count() > 0;
        viewNowButton.setEnabled(hasPhotos);
        viewNowButton.setFocusable(hasPhotos);
        viewNowButton.setAlpha(hasPhotos ? 1f : 0.45f);
        viewNowButton.setOnClickListener(v -> {
            new FramePrefs(this).setSelectedCollectionId(LocalPhotoStore.COLLECTION_ID);
            Intent i = new Intent(this, ArtDisplayActivity.class);
            i.putExtra("collection_id", LocalPhotoStore.COLLECTION_ID);
            startActivity(i);
            finish();
        });
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.setMarginEnd(dp(14));
        btnRow.addView(viewNowButton, vLp);

        Button doneBtn = new Button(this);
        doneBtn.setText("Done");
        doneBtn.setTextColor(getColor(R.color.text_primary));
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        doneBtn.setBackgroundResource(R.drawable.secondary_button_bg);
        doneBtn.setPadding(dp(26), dp(12), dp(26), dp(12));
        doneBtn.setOnClickListener(v -> finish());
        btnRow.addView(doneBtn);

        setContentView(root);
        doneBtn.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (server != null) return;
        String ip = PhotoUploadServer.getLocalIpv4Address();
        if (ip == null) {
            urlTv.setText("Connect this TV to Wi-Fi to upload photos.");
            return;
        }
        server = new PhotoUploadServer(store, ImageCacheManager.getInstance(this), count -> runOnUiThread(() -> {
            updateCountText(count);
            boolean hasAny = count > 0;
            viewNowButton.setEnabled(hasAny);
            viewNowButton.setFocusable(hasAny);
            viewNowButton.setAlpha(hasAny ? 1f : 0.45f);
        }));
        try {
            int port = server.start();
            String url = "http://" + ip + ":" + port;
            urlTv.setText("Or open in a phone browser:  " + url);
            Bitmap qr = generateQrBitmap(url, 420);
            if (qr != null) qrImage.setImageBitmap(qr);
        } catch (Exception e) {
            urlTv.setText("Could not start upload server: " + e.getMessage());
        }
    }

    @Override
    protected void onStop() {
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onStop();
    }

    private void updateCountText(int count) {
        double mb = store.getTotalStorageBytes() / (1024.0 * 1024.0);
        String used = String.format(java.util.Locale.US, "%.1f MB", mb);
        countTv.setText(count + " / " + LocalPhotoStore.getMaxPhotos()
                + " family photos saved  •  " + used + " used");
    }

    private static Bitmap generateQrBitmap(String text, int size) {
        try {
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            int dark = Color.parseColor("#181715");
            int light = Color.parseColor("#EFECE4");
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bmp.setPixel(x, y, matrix.get(x, y) ? dark : light);
                }
            }
            return bmp;
        } catch (Exception ignored) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
