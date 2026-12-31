package ir.hamid.xrayvpn;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * QR scanner for Xray configs (v2.6, violet-glass restyle in v2.7 with
 * flashlight toggle): Camera2 preview + ZXing core
 * decoder (Apache-2.0, bundled; no Play Services needed). Returns the
 * decoded text to MainActivity, which imports it through QrContent /
 * LinkParser. Invalid QR content shows a Persian error and scanning
 * continues.
 */
public class QrScanActivity extends Activity {

    public static final String EXTRA_QR_TEXT = "qr_text";
    private static final int REQ_CAMERA = 21;
    // Camera overlay is intentionally dark in both themes (v4.6):
    // light text over the darkened preview stays readable whatever
    // the camera sees, so these do not follow Theme.
    private static final int BG = Color.parseColor("#0B0714");
    private static final int TXT = Color.parseColor("#F5F2FF");
    private static final int MUTED = Color.parseColor("#A79FC0");
    private static final int VIOLET = Color.parseColor("#B79CFF");
    private static final int BORDER = Color.parseColor("#33265E");

    private TextureView preview;
    private TextView statusTv;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread thread;
    private Handler handler;
    private volatile boolean decoding = false;
    private volatile boolean done = false;
    // True from openCamera() until closeCamera()/error, so the
    // onCreate + onResume pair (and the permission-dialog return)
    // cannot open the camera twice.
    private boolean cameraActive = false;
    private Surface previewSurface;
    private boolean torchOn = false;
    private IconView torchIcon;
    private String lastInvalid = "";
    private long lastInvalidAt = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme.init(this);
        setContentView(buildUi());
        if (checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startPreviewWhenReady();
        } else {
            statusTv.setText(I18n.t("برای اسکن QR به اجازه‌ی دوربین نیاز است؛ ")
                    + I18n.t("تصویر دوربین فقط روی همین گوشی پردازش می‌شود."));
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // Dark violet wash over the camera preview.
        View wash = new View(this);
        wash.setBackgroundColor(Color.parseColor("#660B0714"));
        root.addView(wash, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setLayoutDirection(MainActivity.dir());
        overlay.setGravity(Gravity.CENTER_HORIZONTAL);
        overlay.setPadding(dp(20), dp(20), dp(20), dp(20));

        // Top bar: back (right in RTL), title, flashlight (left).
        FrameLayout top = new FrameLayout(this);
        top.setLayoutDirection(MainActivity.dir());
        FrameLayout back = circleBtn(MainActivity.chevBack(), TXT);
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        backLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        back.setLayoutParams(backLp);
        back.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });
        top.addView(back);
        TextView title = tv(I18n.t("اسکن کد QR"), 19, TXT, true);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        FrameLayout torch = new FrameLayout(this);
        GradientDrawable torchBg = new GradientDrawable();
        torchBg.setShape(GradientDrawable.OVAL);
        torchBg.setColor(Color.parseColor("#B3171126"));
        torchBg.setStroke(Math.max(1, dp(1)), BORDER);
        torch.setBackground(torchBg);
        torchIcon = new IconView(this, IconView.FLASH, MUTED);
        FrameLayout.LayoutParams tiLp = new FrameLayout.LayoutParams(dp(24), dp(24));
        tiLp.gravity = Gravity.CENTER;
        torch.addView(torchIcon, tiLp);
        FrameLayout.LayoutParams torchLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        torchLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        torch.setLayoutParams(torchLp);
        torch.setOnClickListener(v -> toggleTorch());
        top.addView(torch);
        overlay.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        View spacer1 = new View(this);
        overlay.addView(spacer1, new LinearLayout.LayoutParams(1, 0, 1f));

        // Scan frame: violet corner brackets + sweeping scan line.
        UiViews.ScanFrameView frame = new UiViews.ScanFrameView(this);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(272), dp(272));
        flp.gravity = Gravity.CENTER_HORIZONTAL;
        overlay.addView(frame, flp);

        statusTv = tv(I18n.t("کد QR کانفیگ را داخل کادر بگیر"), 16, TXT, true);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setPadding(dp(16), dp(18), dp(16), dp(4));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        overlay.addView(statusTv, slp);

        TextView sub = tv(I18n.t("اسکن به‌صورت خودکار انجام می‌شود."), 13, MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(dp(16), dp(2), dp(16), dp(10));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.gravity = Gravity.CENTER_HORIZONTAL;
        overlay.addView(sub, subLp);

        View spacer2 = new View(this);
        overlay.addView(spacer2, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout cancel = new LinearLayout(this);
        cancel.setOrientation(LinearLayout.HORIZONTAL);
        cancel.setLayoutDirection(MainActivity.dir());
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable btn = new GradientDrawable();
        btn.setColor(Color.parseColor("#B3171126"));
        btn.setCornerRadius(dp(22));
        btn.setStroke(Math.max(1, dp(1)), BORDER);
        cancel.setBackground(btn);
        cancel.addView(tv(I18n.t("لغو و بازگشت"), 15, TXT, true));
        IconView closeIcon = new IconView(this, IconView.CLOSE, TXT);
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        ciLp.setMargins(0, 0, dp(9), 0);
        cancel.addView(closeIcon, ciLp);
        cancel.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });
        overlay.addView(cancel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return root;
    }

    private FrameLayout circleBtn(int icon, int color) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#B3171126"));
        bg.setStroke(Math.max(1, dp(1)), BORDER);
        f.setBackground(bg);
        IconView iv = new IconView(this, icon, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(22), dp(22));
        lp.gravity = Gravity.CENTER;
        f.addView(iv, lp);
        return f;
    }

    private void toggleTorch() {
        torchOn = !torchOn;
        if (torchIcon != null) torchIcon.setIcon(IconView.FLASH, torchOn ? VIOLET : MUTED);
        applyRequest();
    }

    private void applyRequest() {
        if (camera == null || session == null || previewSurface == null
                || reader == null) {
            return;
        }
        try {
            CaptureRequest.Builder req = camera.createCaptureRequest(
                    CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(previewSurface);
            req.addTarget(reader.getSurface());
            req.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            req.set(CaptureRequest.FLASH_MODE, torchOn
                    ? CaptureRequest.FLASH_MODE_TORCH
                    : CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(req.build(), null, handler);
        } catch (CameraAccessException | IllegalStateException ignored) {
        }
    }

    private TextView tv(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) return;
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            statusTv.setText(I18n.t("کد QR کانفیگ را داخل کادر بگیر"));
            startPreviewWhenReady();
        } else {
            statusTv.setText(I18n.t("اجازه‌ی دوربین داده نشد؛ برای اسکن QR از تنظیمات ")
                    + I18n.t("گوشی اجازه‌ی دوربین Hex Pro VPN را فعال کن، یا کانفیگ را ")
                    + I18n.t("با دکمه‌ی «افزودن کانفیگ» بچسبان."));
        }
    }

    private void startPreviewWhenReady() {
        if (preview.isAvailable()) {
            openCamera();
        } else {
            preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
                    openCamera();
                }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
            });
        }
    }

    private void openCamera() {
        if (cameraActive || done) return;
        cameraActive = true;
        decoding = false;
        thread = new HandlerThread("qr-camera");
        thread.start();
        handler = new Handler(thread.getLooper());
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String cameraId = null;
            for (String id : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    cameraId = id;
                    break;
                }
            }
            if (cameraId == null && cm.getCameraIdList().length > 0) {
                cameraId = cm.getCameraIdList()[0];
            }
            if (cameraId == null) {
                cameraActive = false;
                statusTv.setText(I18n.t("دوربینی روی این گوشی پیدا نشد."));
                return;
            }
            reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(this::onFrame, handler);
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    camera = device;
                    startSession();
                }
                @Override public void onDisconnected(CameraDevice device) {
                    device.close();
                    if (camera == device) camera = null;
                    cameraActive = false;
                }
                @Override public void onError(CameraDevice device, int error) {
                    device.close();
                    if (camera == device) camera = null;
                    cameraActive = false;
                    runOnUiThread(() -> statusTv.setText(
                            I18n.t("دوربین باز نشد؛ دوباره تلاش کن.")));
                }
            }, handler);
        } catch (CameraAccessException | SecurityException e) {
            cameraActive = false;
            statusTv.setText(I18n.t("دسترسی به دوربین ممکن نشد؛ اجازه‌ی دوربین را بررسی کن."));
        }
    }

    private void startSession() {
        try {
            SurfaceTexture texture = preview.getSurfaceTexture();
            if (texture == null || camera == null) return;
            texture.setDefaultBufferSize(1280, 720);
            previewSurface = new Surface(texture);
            camera.createCaptureSession(
                    Arrays.asList(previewSurface, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            session = s;
                            applyRequest();
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            runOnUiThread(() -> statusTv.setText(
                                    I18n.t("پیش‌نمایش دوربین راه نیفتاد؛ دوباره تلاش کن.")));
                        }
                    }, handler);
        } catch (CameraAccessException ignored) {
        }
    }

    private void onFrame(ImageReader r) {
        Image image = null;
        try {
            image = r.acquireLatestImage();
            if (image == null || done || decoding) return;
            decoding = true;
            byte[] yuv = yPlane(image);
            int w = image.getWidth(), h = image.getHeight();
            image.close();
            image = null;
            String text = decode(yuv, w, h);
            decoding = false;
            if (text == null) return;
            QrContent content = QrContent.parse(text);
            if (content.kind == QrContent.Kind.INVALID) {
                long now = System.currentTimeMillis();
                if (!text.equals(lastInvalid) || now - lastInvalidAt > 2500) {
                    lastInvalid = text;
                    lastInvalidAt = now;
                    runOnUiThread(() -> statusTv.setText(
                            I18n.t("این QR کانفیگ معتبر Xray نیست؛ QR دیگری را اسکن کن.")));
                }
                return;
            }
            done = true;
            Intent result = new Intent();
            result.putExtra(EXTRA_QR_TEXT, text);
            setResult(RESULT_OK, result);
            runOnUiThread(this::finish);
        } catch (Exception ignored) {
            decoding = false;
        } finally {
            if (image != null) image.close();
        }
    }

    /** Copy the Y plane honouring row stride into a tight array. */
    private byte[] yPlane(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int w = image.getWidth(), h = image.getHeight();
        byte[] out = new byte[w * h];
        byte[] row = new byte[rowStride];
        for (int y = 0; y < h; y++) {
            int remaining = Math.min(rowStride, buffer.remaining());
            if (remaining <= 0) break;
            buffer.get(row, 0, remaining);
            System.arraycopy(row, 0, out, y * w, Math.min(w, remaining));
        }
        return out;
    }

    private String decode(byte[] yuv, int w, int h) {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        QRCodeReader readerZx = new QRCodeReader();
        // Center square crop first (the scan frame), then full frame,
        // each also rotated: back cameras deliver landscape frames.
        int side = Math.min(w, h);
        PlanarYUVLuminanceSource[] sources = {
                new PlanarYUVLuminanceSource(yuv, w, h,
                        (w - side) / 2, (h - side) / 2, side, side, false),
                new PlanarYUVLuminanceSource(yuv, w, h, 0, 0, w, h, false),
        };
        for (PlanarYUVLuminanceSource source : sources) {
            for (int rot = 0; rot < 2; rot++) {
                try {
                    Result result = readerZx.decode(new BinaryBitmap(
                            new HybridBinarizer(source)), hints);
                    if (result != null && result.getText() != null) {
                        return result.getText();
                    }
                } catch (Exception ignored) {
                }
                if (!source.isRotateSupported()) break;
                source = (PlanarYUVLuminanceSource) source.rotateCounterClockwise();
            }
        }
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // onPause() closed the camera; reopen it on return (app
        // switch, screen off/on, permission dialog) instead of
        // leaving a dead preview. openCamera() is guarded, so the
        // initial onCreate -> onResume pair does not double-open,
        // and without permission we do not re-request here (that
        // would loop the dialog); onCreate already asked.
        if (!done && !cameraActive
                && checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
            statusTv.setText(I18n.t("کد QR کانفیگ را داخل کادر بگیر"));
            startPreviewWhenReady();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        closeCamera();
    }

    private void closeCamera() {
        cameraActive = false;
        decoding = false;
        previewSurface = null;
        try {
            if (session != null) session.close();
        } catch (Exception ignored) {
        }
        session = null;
        try {
            if (camera != null) camera.close();
        } catch (Exception ignored) {
        }
        camera = null;
        try {
            if (reader != null) reader.close();
        } catch (Exception ignored) {
        }
        reader = null;
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
    }
}
