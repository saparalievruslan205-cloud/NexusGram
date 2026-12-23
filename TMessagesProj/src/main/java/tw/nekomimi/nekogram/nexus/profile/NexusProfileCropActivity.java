package tw.nekomimi.nekogram.nexus.profile;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ProfileBackdrop;

/**
 * Interactive framing/crop screen for Nexus Profile Studio header backdrops.
 * Supports smooth pinch-to-zoom, 1-finger pan, double-tap zoom toggle, 90° rotation,
 * reset, and a toggleable translucent profile-header guide overlay so users can align
 * tall photos precisely behind their avatar and action buttons.
 */
public class NexusProfileCropActivity extends BaseFragment {

    private static final float MIN_ASPECT = 0.78f;
    private static final float MAX_ASPECT = 1.35f;
    private static final float DEFAULT_ASPECT = 1.06f;
    private static final float MAX_ZOOM_FACTOR = 4.5f;
    private static final float DOUBLE_TAP_ZOOM = 2.2f;
    private static final float PORTRAIT_VERTICAL_BIAS = 0.34f;

    @NonNull
    private final Bitmap sourceBitmap;
    private final boolean saveSourceToo;
    @NonNull
    private final Utilities.Callback<Bitmap> onApplied;

    private CropStageView stageView;
    private TextView applyButton;
    private ImageView guideButton;
    private boolean applying;
    private boolean destroyed;

    public NexusProfileCropActivity(
            @NonNull Bitmap sourceBitmap,
            boolean saveSourceToo,
            @NonNull Utilities.Callback<Bitmap> onApplied) {
        super();
        this.sourceBitmap = sourceBitmap;
        this.saveSourceToo = saveSourceToo;
        this.onApplied = onApplied;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setBackgroundColor(0xFF0E1117);
        actionBar.setTitleColor(Color.WHITE);
        actionBar.setItemsColor(Color.WHITE, false);
        actionBar.setItemsBackgroundColor(0x28FFFFFF, false);
        actionBar.setTitle(LocaleController.getString(R.string.NexusProfileCropTitle));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1 && !applying) {
                    finishFragment();
                }
            }
        });

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E1117);

        stageView = new CropStageView(context, sourceBitmap);
        root.addView(stageView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        // Subtle hint above bottom controls
        TextView hintView = new TextView(context);
        hintView.setText(LocaleController.getString(R.string.NexusProfileCropHint));
        hintView.setTextColor(0xB8FFFFFF);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        hintView.setGravity(Gravity.CENTER);
        hintView.setPadding(dp(20), dp(8), dp(20), dp(8));
        root.addView(hintView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // Bottom toolbar
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF151922);
        bar.setPadding(dp(12), dp(10), dp(12), dp(14));

        ImageView rotateBtn = createToolbarIcon(context, R.drawable.msg_photo_rotate,
                LocaleController.getString(R.string.NexusProfileCropRotate));
        rotateBtn.setOnClickListener(v -> {
            if (!applying && stageView != null) {
                stageView.rotate90();
            }
        });
        bar.addView(rotateBtn, LayoutHelper.createLinear(44, 44, 0, 0, 4, 0));

        guideButton = createToolbarIcon(context, R.drawable.msg_photo_settings,
                LocaleController.getString(R.string.NexusProfileCropGuide));
        guideButton.setColorFilter(Color.WHITE);
        guideButton.setOnClickListener(v -> {
            if (stageView != null) {
                boolean shown = stageView.toggleHeaderGuide();
                guideButton.setColorFilter(shown ? 0xFF60A5FA : 0x99FFFFFF);
            }
        });
        bar.addView(guideButton, LayoutHelper.createLinear(44, 44, 0, 0, 4, 0));

        TextView resetBtn = new TextView(context);
        resetBtn.setText(LocaleController.getString(R.string.NexusProfileCropReset));
        resetBtn.setTextColor(0xDDFFFFFF);
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        resetBtn.setBackground(Theme.createSelectorDrawable(0x28FFFFFF, Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        resetBtn.setOnClickListener(v -> {
            if (!applying && stageView != null) {
                stageView.resetTransform();
            }
        });
        bar.addView(resetBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, 4, 0, 8, 0));

        bar.addView(new View(context), LayoutHelper.createLinear(0, 1, 1f));

        applyButton = new TextView(context);
        applyButton.setText(LocaleController.getString(R.string.NexusProfileCropApply));
        applyButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f);
        applyButton.setTypeface(AndroidUtilities.bold());
        applyButton.setTextColor(Color.WHITE);
        applyButton.setGravity(Gravity.CENTER);
        applyButton.setSingleLine(true);
        applyButton.setEllipsize(TextUtils.TruncateAt.END);
        applyButton.setPadding(dp(22), dp(10), dp(22), dp(10));
        GradientDrawable applyBg = new GradientDrawable();
        applyBg.setCornerRadius(dp(12));
        applyBg.setColor(0xFF2B82E8);
        applyButton.setBackground(applyBg);
        applyButton.setOnClickListener(v -> commitCrop());
        bar.addView(applyButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 42));

        root.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        fragmentView = root;
        return fragmentView;
    }

    private ImageView createToolbarIcon(@NonNull Context context, int iconRes, @NonNull String contentDesc) {
        ImageView iv = new ImageView(context);
        iv.setImageResource(iconRes);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setColorFilter(Color.WHITE);
        iv.setContentDescription(contentDesc);
        iv.setBackground(Theme.createSelectorDrawable(0x28FFFFFF, Theme.RIPPLE_MASK_CIRCLE_20DP));
        return iv;
    }

    @Override
    public boolean isLightStatusBar() {
        return false;
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (applying) {
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        if (!applying) {
            ProfileBackdrop.recycleSafelyAfterQueue(sourceBitmap);
        }
        super.onFragmentDestroy();
    }

    private void commitCrop() {
        if (applying || stageView == null || sourceBitmap.isRecycled()) {
            return;
        }
        final RectF normalizedCrop = stageView.getNormalizedCropRect();
        final int rotation = stageView.getRotationDegrees();
        applying = true;
        if (applyButton != null) {
            applyButton.setEnabled(false);
            applyButton.setAlpha(0.6f);
        }

        Utilities.globalQueue.postRunnable(() -> {
            Bitmap cropped = cropBitmap(sourceBitmap, normalizedCrop, rotation, NexusProfileConfig.MAX_IMPORT_DIMENSION);
            boolean saved = cropped != null && NexusProfileConfig.saveCroppedBackdropBitmap(
                    cropped, saveSourceToo ? sourceBitmap : null);
            if (!saved && cropped != null && !cropped.isRecycled()) {
                cropped.recycle();
                cropped = null;
            }
            final Bitmap finalCropped = cropped;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) {
                    ProfileBackdrop.recycleSafelyAfterQueue(finalCropped);
                    ProfileBackdrop.recycleSafelyAfterQueue(sourceBitmap);
                    return;
                }
                applying = false;
                if (finalCropped == null) {
                    if (applyButton != null) {
                        applyButton.setEnabled(true);
                        applyButton.setAlpha(1f);
                    }
                    return;
                }
                onApplied.run(finalCropped);
                finishFragment();
            });
        });
    }

    // ---- Pure Static Crop Math (Unit-Tested) ----

    /**
     * Computes the profile header aspect ratio (width / height) clamped to a clean range so
     * framing matches {@code ProfileActivity}'s header banner proportions across screen sizes.
     */
    public static float computeHeaderAspectRatio(int screenWidthPx, int headerHeightPx) {
        if (screenWidthPx <= 0 || headerHeightPx <= 0) {
            return DEFAULT_ASPECT;
        }
        float raw = (float) screenWidthPx / headerHeightPx;
        return Math.max(MIN_ASPECT, Math.min(MAX_ASPECT, raw));
    }

    /**
     * Converts a screen-space crop rectangle into a normalized {@code [0..1]} rectangle inside
     * the oriented bitmap dimensions using the inverse of {@code imageMatrix}.
     */
    @NonNull
    public static RectF computeNormalizedCropRect(
            int bitmapW,
            int bitmapH,
            @NonNull RectF cropRect,
            @NonNull Matrix imageMatrix) {
        if (bitmapW <= 0 || bitmapH <= 0 || cropRect.width() <= 0f || cropRect.height() <= 0f) {
            return new RectF(0f, 0f, 1f, 1f);
        }
        Matrix inverse = new Matrix();
        if (!imageMatrix.invert(inverse)) {
            return new RectF(0f, 0f, 1f, 1f);
        }
        RectF mapped = new RectF(cropRect);
        inverse.mapRect(mapped);
        float left = clamp01(mapped.left / bitmapW);
        float top = clamp01(mapped.top / bitmapH);
        float right = clamp01(mapped.right / bitmapW);
        float bottom = clamp01(mapped.bottom / bitmapH);
        if (right <= left + 0.001f || bottom <= top + 0.001f) {
            return new RectF(0f, 0f, 1f, 1f);
        }
        return new RectF(left, top, right, bottom);
    }

    /**
     * Rotates {@code source} by {@code rotationDegrees} (multiple of 90°), extracts the normalized
     * crop region, and scales down if the longest edge exceeds {@code maxOutputDim}.
     * Caller owns the returned {@link Bitmap}.
     */
    @Nullable
    public static Bitmap cropBitmap(
            @NonNull Bitmap source,
            @NonNull RectF normalizedCrop,
            int rotationDegrees,
            int maxOutputDim) {
        if (source.isRecycled() || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return null;
        }
        int normRot = ((rotationDegrees % 360) + 360) % 360;
        Bitmap oriented = source;
        boolean createdOriented = false;
        if (normRot != 0) {
            Matrix rotMatrix = new Matrix();
            rotMatrix.postRotate(normRot);
            oriented = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), rotMatrix, true);
            createdOriented = (oriented != source);
        }

        try {
            int ow = oriented.getWidth();
            int oh = oriented.getHeight();
            int left = Math.max(0, Math.min(ow - 1, Math.round(clamp01(normalizedCrop.left) * ow)));
            int top = Math.max(0, Math.min(oh - 1, Math.round(clamp01(normalizedCrop.top) * oh)));
            int right = Math.max(left + 1, Math.min(ow, Math.round(clamp01(normalizedCrop.right) * ow)));
            int bottom = Math.max(top + 1, Math.min(oh, Math.round(clamp01(normalizedCrop.bottom) * oh)));
            int cropW = right - left;
            int cropH = bottom - top;

            int longest = Math.max(cropW, cropH);
            Matrix scaleMatrix = null;
            if (maxOutputDim > 0 && longest > maxOutputDim) {
                float scale = (float) maxOutputDim / longest;
                scaleMatrix = new Matrix();
                scaleMatrix.postScale(scale, scale);
            }
            Bitmap result = Bitmap.createBitmap(oriented, left, top, cropW, cropH, scaleMatrix, true);
            if (result == source) {
                return result.copy(Bitmap.Config.ARGB_8888, false);
            }
            if (result == oriented && createdOriented) {
                createdOriented = false;
            }
            return result;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (createdOriented && oriented != null && !oriented.isRecycled()) {
                oriented.recycle();
            }
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    // ---- Interactive Crop Stage View (Zero Per-Frame Allocations) ----

    @SuppressLint("ClickableViewAccessibility")
    private static final class CropStageView extends FrameLayout {

        private final Bitmap source;
        private int rotationDegrees;
        private boolean showHeaderGuide = true;

        private final Matrix drawMatrix = new Matrix();
        private final Matrix tempInverse = new Matrix();
        private final float[] matrixValues = new float[9];

        private final RectF cropRect = new RectF();
        private final RectF guideRect = new RectF();
        private final Rect srcRect = new Rect();
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint dimPaint = new Paint();
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint guideStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;

        private float minScale = 1f;
        private float currentScale = 1f;
        private float transX;
        private float transY;
        private float lastTouchX;
        private float lastTouchY;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private boolean dragging;
        private int lastW;
        private int lastH;

        CropStageView(@NonNull Context context, @NonNull Bitmap source) {
            super(context);
            this.source = source;
            setWillNotDraw(false);

            dimPaint.setColor(0xB8000000);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setColor(0xE6FFFFFF);
            borderPaint.setStrokeWidth(dpf2(1.5f));
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setColor(0x44FFFFFF);
            gridPaint.setStrokeWidth(dpf2(0.8f));
            handlePaint.setStyle(Paint.Style.STROKE);
            handlePaint.setColor(Color.WHITE);
            handlePaint.setStrokeWidth(dpf2(3.2f));
            handlePaint.setStrokeCap(Paint.Cap.ROUND);
            guidePaint.setStyle(Paint.Style.FILL);
            guidePaint.setColor(0x28FFFFFF);
            guideStrokePaint.setStyle(Paint.Style.STROKE);
            guideStrokePaint.setColor(0x66FFFFFF);
            guideStrokePaint.setStrokeWidth(dpf2(1.1f));

            scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(@NonNull ScaleGestureDetector detector) {
                    applyScale(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });

            gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(@NonNull MotionEvent e) {
                    float target = currentScale > minScale * 1.35f ? minScale : minScale * DOUBLE_TAP_ZOOM;
                    float factor = target / Math.max(0.0001f, currentScale);
                    applyScale(factor, e.getX(), e.getY());
                    return true;
                }
            });
        }

        int getRotationDegrees() {
            return rotationDegrees;
        }

        boolean toggleHeaderGuide() {
            showHeaderGuide = !showHeaderGuide;
            invalidate();
            return showHeaderGuide;
        }

        void rotate90() {
            rotationDegrees = (rotationDegrees + 90) % 360;
            resetTransform();
        }

        void resetTransform() {
            if (cropRect.width() <= 0f || cropRect.height() <= 0f) {
                return;
            }
            float ow = getOrientedWidth();
            float oh = getOrientedHeight();
            float scaleX = cropRect.width() / ow;
            float scaleY = cropRect.height() / oh;
            minScale = Math.max(scaleX, scaleY);
            currentScale = minScale;

            float scaledW = ow * currentScale;
            float scaledH = oh * currentScale;
            transX = cropRect.left + (cropRect.width() - scaledW) * 0.5f;
            float vBias = oh > ow * 1.05f ? PORTRAIT_VERTICAL_BIAS : 0.5f;
            transY = cropRect.top + (cropRect.height() - scaledH) * vBias;
            clampAndSyncMatrix();
            invalidate();
        }

        @NonNull
        RectF getNormalizedCropRect() {
            updateDrawMatrix();
            return computeNormalizedCropRect(getOrientedWidth(), getOrientedHeight(), cropRect, drawMatrix);
        }

        private int getOrientedWidth() {
            return (rotationDegrees == 90 || rotationDegrees == 270) ? source.getHeight() : source.getWidth();
        }

        private int getOrientedHeight() {
            return (rotationDegrees == 90 || rotationDegrees == 270) ? source.getWidth() : source.getHeight();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) {
                return;
            }
            lastW = w;
            lastH = h;
            float padX = dp(20);
            float padY = dp(20);
            float availW = Math.max(dp(120), w - padX * 2f);
            float availH = Math.max(dp(120), h - padY * 2f);

            int estHeaderH = AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight() + dp(226);
            float targetAspect;
            if (NexusProfileConfig.getBackdropCoverage() == NexusProfileConfig.BackdropCoverage.FULL_PROFILE) {
                targetAspect = Math.max(0.45f, Math.min(0.68f,
                        (float) AndroidUtilities.displaySize.x / Math.max(1, AndroidUtilities.displaySize.y)));
            } else {
                targetAspect = computeHeaderAspectRatio(AndroidUtilities.displaySize.x, estHeaderH);
            }

            float cw = availW;
            float ch = cw / targetAspect;
            if (ch > availH) {
                ch = availH;
                cw = ch * targetAspect;
            }
            float left = (w - cw) * 0.5f;
            float top = (h - ch) * 0.5f;
            cropRect.set(left, top, left + cw, top + ch);
            resetTransform();
        }

        private void applyScale(float factor, float focusX, float focusY) {
            float maxScale = minScale * MAX_ZOOM_FACTOR;
            float newScale = Math.max(minScale, Math.min(maxScale, currentScale * factor));
            float applied = newScale / Math.max(0.0001f, currentScale);
            transX = focusX - (focusX - transX) * applied;
            transY = focusY - (focusY - transY) * applied;
            currentScale = newScale;
            clampAndSyncMatrix();
            invalidate();
        }

        private void clampAndSyncMatrix() {
            float scaledW = getOrientedWidth() * currentScale;
            float scaledH = getOrientedHeight() * currentScale;
            float minX = cropRect.right - scaledW;
            float maxX = cropRect.left;
            float minY = cropRect.bottom - scaledH;
            float maxY = cropRect.top;
            if (minX > maxX) {
                transX = (minX + maxX) * 0.5f;
            } else {
                transX = Math.max(minX, Math.min(maxX, transX));
            }
            if (minY > maxY) {
                transY = (minY + maxY) * 0.5f;
            } else {
                transY = Math.max(minY, Math.min(maxY, transY));
            }
            updateDrawMatrix();
        }

        private void updateDrawMatrix() {
            drawMatrix.reset();
            drawMatrix.postScale(currentScale, currentScale);
            drawMatrix.postTranslate(transX, transY);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            gestureDetector.onTouchEvent(event);
            scaleDetector.onTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                activePointerId = event.getPointerId(0);
                lastTouchX = event.getX(0);
                lastTouchY = event.getY(0);
                dragging = true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                int idx = event.findPointerIndex(activePointerId);
                if (idx < 0) {
                    idx = 0;
                    activePointerId = event.getPointerId(0);
                    lastTouchX = event.getX(0);
                    lastTouchY = event.getY(0);
                }
                if (dragging && !scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    float dx = event.getX(idx) - lastTouchX;
                    float dy = event.getY(idx) - lastTouchY;
                    transX += dx;
                    transY += dy;
                    clampAndSyncMatrix();
                    invalidate();
                }
                lastTouchX = event.getX(idx);
                lastTouchY = event.getY(idx);
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                int pointerIndex = event.getActionIndex();
                int pointerId = event.getPointerId(pointerIndex);
                if (pointerId == activePointerId) {
                    int newIndex = pointerIndex == 0 ? 1 : 0;
                    if (newIndex < event.getPointerCount()) {
                        activePointerId = event.getPointerId(newIndex);
                        lastTouchX = event.getX(newIndex);
                        lastTouchY = event.getY(newIndex);
                        dragging = true;
                    } else {
                        activePointerId = MotionEvent.INVALID_POINTER_ID;
                        dragging = false;
                    }
                } else {
                    int idx = event.findPointerIndex(activePointerId);
                    if (idx >= 0) {
                        lastTouchX = event.getX(idx);
                        lastTouchY = event.getY(idx);
                    }
                    dragging = true;
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                dragging = false;
            }
            return true;
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || source.isRecycled()) {
                return;
            }

            // 1. Oriented bitmap transformed by user pan/zoom
            canvas.save();
            canvas.concat(drawMatrix);
            if (rotationDegrees == 90) {
                canvas.translate(source.getHeight(), 0f);
                canvas.rotate(90f);
            } else if (rotationDegrees == 180) {
                canvas.translate(source.getWidth(), source.getHeight());
                canvas.rotate(180f);
            } else if (rotationDegrees == 270) {
                canvas.translate(0f, source.getWidth());
                canvas.rotate(270f);
            }
            srcRect.set(0, 0, source.getWidth(), source.getHeight());
            canvas.drawBitmap(source, srcRect, srcRect, bitmapPaint);
            canvas.restore();

            // 2. Dim outer area strictly outside cropRect (4 rects, zero Path allocation)
            canvas.drawRect(0f, 0f, w, cropRect.top, dimPaint);
            canvas.drawRect(0f, cropRect.bottom, w, h, dimPaint);
            canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, dimPaint);
            canvas.drawRect(cropRect.right, cropRect.top, w, cropRect.bottom, dimPaint);

            // 3. Subtle 3x3 framing grid
            float thirdW = cropRect.width() / 3f;
            float thirdH = cropRect.height() / 3f;
            canvas.drawLine(cropRect.left + thirdW, cropRect.top, cropRect.left + thirdW, cropRect.bottom, gridPaint);
            canvas.drawLine(cropRect.left + thirdW * 2f, cropRect.top, cropRect.left + thirdW * 2f, cropRect.bottom, gridPaint);
            canvas.drawLine(cropRect.left, cropRect.top + thirdH, cropRect.right, cropRect.top + thirdH, gridPaint);
            canvas.drawLine(cropRect.left, cropRect.top + thirdH * 2f, cropRect.right, cropRect.top + thirdH * 2f, gridPaint);

            // 4. Optional translucent Profile Header guide (Avatar + Name + 4 Action Pills)
            if (showHeaderGuide && cropRect.width() > dp(120) && cropRect.height() > dp(120)) {
                float cx = cropRect.centerX();
                float cw = cropRect.width();
                float ch = cropRect.height();

                float avR = Math.min(cw, ch) * 0.145f;
                float avCy = cropRect.top + ch * 0.36f;
                canvas.drawCircle(cx, avCy, avR, guidePaint);
                canvas.drawCircle(cx, avCy, avR, guideStrokePaint);

                float nameW = cw * 0.38f;
                float nameH = dp(10);
                float nameTop = avCy + avR + ch * 0.055f;
                guideRect.set(cx - nameW * 0.5f, nameTop, cx + nameW * 0.5f, nameTop + nameH);
                canvas.drawRoundRect(guideRect, nameH * 0.5f, nameH * 0.5f, guidePaint);

                float subW = cw * 0.24f;
                float subH = dp(6);
                float subTop = nameTop + nameH + dp(6);
                guideRect.set(cx - subW * 0.5f, subTop, cx + subW * 0.5f, subTop + subH);
                canvas.drawRoundRect(guideRect, subH * 0.5f, subH * 0.5f, guidePaint);

                float padX = cw * 0.05f;
                float gap = cw * 0.03f;
                float btnW = (cw - padX * 2f - gap * 2f) / 3f;
                float btnH = ch * 0.17f;
                float btnTop = cropRect.bottom - ch * 0.06f - btnH;
                float btnRad = dp(10);
                for (int i = 0; i < 3; i++) {
                    float bx = cropRect.left + padX + i * (btnW + gap);
                    guideRect.set(bx, btnTop, bx + btnW, btnTop + btnH);
                    canvas.drawRoundRect(guideRect, btnRad, btnRad, guidePaint);
                    canvas.drawRoundRect(guideRect, btnRad, btnRad, guideStrokePaint);
                }
            }

            // 5. Crisp crop box border & L-corner handles
            canvas.drawRect(cropRect, borderPaint);
            float hLen = dp(18);
            // Top-left
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left + hLen, cropRect.top, handlePaint);
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left, cropRect.top + hLen, handlePaint);
            // Top-right
            canvas.drawLine(cropRect.right, cropRect.top, cropRect.right - hLen, cropRect.top, handlePaint);
            canvas.drawLine(cropRect.right, cropRect.top, cropRect.right, cropRect.top + hLen, handlePaint);
            // Bottom-left
            canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left + hLen, cropRect.bottom, handlePaint);
            canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left, cropRect.bottom - hLen, handlePaint);
            // Bottom-right
            canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right - hLen, cropRect.bottom, handlePaint);
            canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right, cropRect.bottom - hLen, handlePaint);
        }
    }
}
