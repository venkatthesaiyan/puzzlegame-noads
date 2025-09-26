package com.targetedapps.androidpuzzlegame;

import android.content.Intent;
import android.content.res.AssetManager;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static java.lang.Math.abs;

/**
 * PuzzleActivity — performs image loading & heavy splitting on a background thread,
 * then creates PuzzlePiece views on the UI thread.
 */
public class PuzzleActivity extends AppCompatActivity {
    private static final String TAG = "PuzzleActivity";

    private ImageView imageView;
    private RelativeLayout layout;

    private ArrayList<PuzzlePiece> pieces;
    private String mCurrentPhotoPath;
    private String mCurrentPhotoUri;
    private String assetName;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_puzzle);

        layout = findViewById(R.id.layout);
        imageView = findViewById(R.id.imageView);

        Intent intent = getIntent();
        assetName = intent.getStringExtra("assetName");
        mCurrentPhotoPath = intent.getStringExtra("mCurrentPhotoPath");
        mCurrentPhotoUri = intent.getStringExtra("mCurrentPhotoUri");

        // Wait for ImageView to be laid out so we have dimensions
        imageView.post(() -> {
            loadImageIntoImageViewThenPreparePuzzle();
        });
    }

    private void loadImageIntoImageViewThenPreparePuzzle() {
        // Load image synchronously into imageView (small work) then do heavy splitting async.
        try {
            if (assetName != null) {
                loadImageFromAsset(assetName, imageView);
            } else if (mCurrentPhotoPath != null) {
                loadImageFromPath(mCurrentPhotoPath, imageView);
            } else if (mCurrentPhotoUri != null) {
                imageView.setImageURI(Uri.parse(mCurrentPhotoUri));
            } else {
                showToast("No image provided");
                return;
            }

            // Now offload splitting & bitmap manipulation to background thread
            executor.submit(() -> {
                try {
                    List<PuzzlePieceData> pieceDataList = computePuzzlePieceData();
                    // Post creation of views to main thread
                    mainHandler.post(() -> createPieceViewsOnUi(pieceDataList));
                } catch (Exception e) {
                    Log.e(TAG, "Error creating puzzle pieces", e);
                    mainHandler.post(() -> showToast("Failed to prepare puzzle: " + e.getMessage()));
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "loadImage error", e);
            showToast("Error loading image: " + e.getMessage());
        }
    }

    /**
     * Load image from assets resized to ImageView dimensions
     */
    private void loadImageFromAsset(String assetName, ImageView iv) throws IOException {
        AssetManager assetManager = getAssets();
        int targetW = Math.max(1, iv.getWidth());
        int targetH = Math.max(1, iv.getHeight());

        try (InputStream isBounds = assetManager.open("img/" + assetName)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(isBounds, null, options);

            int photoW = options.outWidth;
            int photoH = options.outHeight;
            int scaleFactor = 1;
            if (photoW > 0 && photoH > 0) {
                scaleFactor = Math.max(1, Math.min(photoW / targetW, photoH / targetH));
            }

            try (InputStream isBitmap = assetManager.open("img/" + assetName)) {
                options.inJustDecodeBounds = false;
                options.inSampleSize = scaleFactor;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeStream(isBitmap, null, options);
                if (bmp != null) iv.setImageBitmap(bmp);
            }
        }
    }

    /**
     * Load image from local path (handling EXIF rotation)
     */
    private void loadImageFromPath(String path, ImageView iv) {
        int targetW = Math.max(1, iv.getWidth());
        int targetH = Math.max(1, iv.getHeight());

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);

        int photoW = options.outWidth;
        int photoH = options.outHeight;
        int scaleFactor = 1;
        if (photoW > 0 && photoH > 0) {
            scaleFactor = Math.max(1, Math.min(photoW / targetW, photoH / targetH));
        }

        options.inJustDecodeBounds = false;
        options.inSampleSize = scaleFactor;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap bmp = BitmapFactory.decodeFile(path, options);
        if (bmp == null) return;

        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED);
            Bitmap rotated = bmp;
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    rotated = rotateImage(bmp, 90);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    rotated = rotateImage(bmp, 180);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    rotated = rotateImage(bmp, 270);
                    break;
                default:
                    // keep
            }
            iv.setImageBitmap(rotated);
        } catch (IOException e) {
            iv.setImageBitmap(bmp);
        }
    }

    /**
     * Create puzzle piece data on background thread (bitmaps + coordinates).
     * Return a list of lightweight data objects that will be used on UI thread to create views.
     */
    private List<PuzzlePieceData> computePuzzlePieceData() {
        final int rows = 4;
        final int cols = 3;

        Drawable drawable = imageView.getDrawable();
        if (drawable == null) throw new IllegalStateException("ImageView has no drawable");

        Bitmap fullBitmap = getBitmapFromDrawable(drawable);
        if (fullBitmap == null) throw new IllegalStateException("Failed to obtain bitmap");

        // get displayed bitmap position/size inside ImageView
        int[] dims = getBitmapPositionInsideImageView(imageView);
        int displayLeft = dims[0];
        int displayTop = dims[1];
        int displayW = dims[2];
        int displayH = dims[3];

        // safe crop dimensions (guard against negative)
        int cropLeft = Math.max(0, abs(displayLeft));
        int cropTop = Math.max(0, abs(displayTop));
        int cropW = Math.max(1, displayW - 2 * Math.abs(displayLeft));
        int cropH = Math.max(1, displayH - 2 * Math.abs(displayTop));

        // scale original bitmap to displayed size to make coordinates match
        Bitmap scaled = Bitmap.createScaledBitmap(fullBitmap, displayW, displayH, true);

        // guard crop bounds
        cropLeft = Math.min(cropLeft, scaled.getWidth() - 1);
        cropTop = Math.min(cropTop, scaled.getHeight() - 1);
        cropW = Math.min(cropW, scaled.getWidth() - cropLeft);
        cropH = Math.min(cropH, scaled.getHeight() - cropTop);

        Bitmap cropped = Bitmap.createBitmap(scaled, cropLeft, cropTop, cropW, cropH);

        int pieceWidth = cropW / cols;
        int pieceHeight = cropH / rows;

        List<PuzzlePieceData> result = new ArrayList<>(rows * cols);

        int yCoord = 0;
        for (int r = 0; r < rows; r++) {
            int xCoord = 0;
            for (int c = 0; c < cols; c++) {
                int offsetX = (c > 0) ? pieceWidth / 3 : 0;
                int offsetY = (r > 0) ? pieceHeight / 3 : 0;

                int srcX = Math.max(0, xCoord - offsetX);
                int srcY = Math.max(0, yCoord - offsetY);
                int srcW = Math.min(pieceWidth + offsetX, cropped.getWidth() - srcX);
                int srcH = Math.min(pieceHeight + offsetY, cropped.getHeight() - srcY);

                if (srcW <= 0 || srcH <= 0) {
                    // skip if bad
                    xCoord += pieceWidth;
                    continue;
                }

                Bitmap pieceBmp = Bitmap.createBitmap(cropped, srcX, srcY, srcW, srcH);

                // create mask on background to save UI time (optional)
                Bitmap shaped = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(shaped);
                Path path = createPuzzlePiecePath(r, c, rows, cols, srcW, srcH, offsetX, offsetY, pieceHeight);

                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStyle(Paint.Style.FILL);
                canvas.drawPath(path, p);

                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
                canvas.drawBitmap(pieceBmp, 0, 0, p);

                // add border (drawn later on UI if desired)
                // save metadata: original x/y relative to imageView (so we can snap to correct place)
                int finalX = xCoord - offsetX + imageView.getLeft();
                int finalY = yCoord - offsetY + imageView.getTop();

                PuzzlePieceData data = new PuzzlePieceData(shaped, finalX, finalY, srcW, srcH);
                result.add(data);

                xCoord += pieceWidth;
            }
            yCoord += pieceHeight;
        }

        return result;
    }

    /**
     * Create PuzzlePiece views on UI thread using precomputed bitmaps and metadata.
     */
    private void createPieceViewsOnUi(List<PuzzlePieceData> pieceDataList) {
        if (isFinishing()) return;

        pieces = new ArrayList<>(pieceDataList.size());
        TouchListener touchListener = new TouchListener(this);
        Random random = new Random();

        int layoutWidth = layout.getWidth();
        int layoutHeight = layout.getHeight();

        for (PuzzlePieceData d : pieceDataList) {
            PuzzlePiece piece = new PuzzlePiece(getApplicationContext());
            piece.setImageBitmap(d.bitmap);
            piece.xCoord = d.origX;
            piece.yCoord = d.origY;
            piece.pieceWidth = d.width;
            piece.pieceHeight = d.height;

            piece.setOnTouchListener(touchListener);
            layout.addView(piece);

            // position randomly near bottom
            RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) piece.getLayoutParams();
            int left = Math.max(0, Math.min(Math.max(1, layoutWidth - piece.pieceWidth),
                    random.nextInt(Math.max(1, layoutWidth - piece.pieceWidth))));
            int top = Math.max(0, layoutHeight - piece.pieceHeight);

            params.leftMargin = left;
            params.topMargin = top;
            piece.setLayoutParams(params);

            pieces.add(piece);
        }

        // shuffle view order so pieces appear mixed
        Collections.shuffle(pieces);
    }

    /**
     * Utility: convert Drawable -> Bitmap (works for non-bitmap drawables too)
     */
    private Bitmap getBitmapFromDrawable(Drawable drawable) {
        if (drawable instanceof BitmapDrawable) {
            BitmapDrawable bd = (BitmapDrawable) drawable;
            return bd.getBitmap();
        }

        int w = Math.max(1, drawable.getIntrinsicWidth());
        int h = Math.max(1, drawable.getIntrinsicHeight());
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return bmp;
    }

    public static Bitmap rotateImage(Bitmap source, float angle) {
        Matrix matrix = new Matrix();
        matrix.postRotate(angle);
        return Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
    }

    /**
     * Create the path that shapes one puzzle piece.
     * (Same algorithm as before)
     */
    private Path createPuzzlePiecePath(int row, int col, int rows, int cols,
                                       int width, int height, int offsetX, int offsetY, int pieceHeight) {
        int bumpSize = Math.max(4, pieceHeight / 4);
        Path path = new Path();
        path.moveTo(offsetX, offsetY);

        // Top
        if (row == 0) {
            path.lineTo(width, offsetY);
        } else {
            path.lineTo(offsetX + width / 3, offsetY);
            path.cubicTo(offsetX + width / 6, offsetY - bumpSize,
                    offsetX + width * 5 / 6, offsetY - bumpSize,
                    offsetX + width * 2 / 3, offsetY);
            path.lineTo(width, offsetY);
        }

        // Right
        if (col == cols - 1) {
            path.lineTo(width, height);
        } else {
            path.lineTo(width, offsetY + height / 3);
            path.cubicTo(width - bumpSize, offsetY + height / 6,
                    width - bumpSize, offsetY + height * 5 / 6,
                    width, offsetY + height * 2 / 3);
            path.lineTo(width, height);
        }

        // Bottom
        if (row == rows - 1) {
            path.lineTo(offsetX, height);
        } else {
            path.lineTo(offsetX + width * 2 / 3, height);
            path.cubicTo(offsetX + width * 5 / 6, height - bumpSize,
                    offsetX + width / 6, height - bumpSize,
                    offsetX + width / 3, height);
            path.lineTo(offsetX, height);
        }

        // Left
        if (col == 0) {
            path.close();
        } else {
            path.lineTo(offsetX, offsetY + height * 2 / 3);
            path.cubicTo(offsetX - bumpSize, offsetY + height * 5 / 6,
                    offsetX - bumpSize, offsetY + height / 6,
                    offsetX, offsetY + height / 3);
            path.close();
        }

        return path;
    }

    /**
     * Get bitmap position inside ImageView (left, top, displayedWidth, displayedHeight)
     */
    private int[] getBitmapPositionInsideImageView(ImageView imageView) {
        int[] ret = new int[4];
        Drawable drawable = imageView.getDrawable();
        if (drawable == null) return ret;

        float[] matrixValues = new float[9];
        imageView.getImageMatrix().getValues(matrixValues);

        float scaleX = matrixValues[Matrix.MSCALE_X];
        float scaleY = matrixValues[Matrix.MSCALE_Y];

        int origW = drawable.getIntrinsicWidth();
        int origH = drawable.getIntrinsicHeight();

        int actW = Math.max(1, Math.round(origW * scaleX));
        int actH = Math.max(1, Math.round(origH * scaleY));

        int imgW = imageView.getWidth();
        int imgH = imageView.getHeight();

        int left = (imgW - actW) / 2;
        int top = (imgH - actH) / 2;

        ret[0] = left;
        ret[1] = top;
        ret[2] = actW;
        ret[3] = actH;

        return ret;
    }

    /**
     * Minimal data holder created on background thread then used on UI to instantiate views.
     */
    private static class PuzzlePieceData {
        final Bitmap bitmap;
        final int origX, origY;
        final int width, height;

        PuzzlePieceData(Bitmap bitmap, int origX, int origY, int width, int height) {
            this.bitmap = bitmap;
            this.origX = origX;
            this.origY = origY;
            this.width = width;
            this.height = height;
        }
    }

    private void showToast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    public void checkGameOver() {
        if (isGameOver()) {
            finish();
        }
    }

    private boolean isGameOver() {
        if (pieces == null) return false;
        for (PuzzlePiece piece : pieces) {
            if (piece.canMove) return false;
        }
        return true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Stop background executor gracefully
        executor.shutdownNow();
    }
}
