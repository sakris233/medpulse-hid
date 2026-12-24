package com.bletyper.app.media;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * Full-resolution camera capture and OCR image pre-processing helper backed by {@link LocalPhotoProvider}.
 * Replaces low-resolution {@code extras.get("data")} thumbnails with {@code MediaStore.EXTRA_OUTPUT},
 * safe {@code inSampleSize} decoding, EXIF orientation correction, proportional scaling (&lt;= 1600px),
 * and JPEG 85% compression.
 */
public final class PhotoCaptureHelper {

    public static final int DEFAULT_MAX_LONG_EDGE_PX = 1600;
    public static final int DEFAULT_JPEG_QUALITY = 85;

    private PhotoCaptureHelper() {
    }

    /**
     * Holds the constructed camera {@link Intent} together with its backing temp photo {@link File} and {@link Uri}.
     */
    public static final class CaptureRequest {
        public final Intent intent;
        public final File photoFile;
        public final Uri photoUri;

        public CaptureRequest(Intent intent, File photoFile, Uri photoUri) {
            this.intent = intent;
            this.photoFile = photoFile;
            this.photoUri = photoUri;
        }
    }

    /**
     * Creates a temp photo file via {@link LocalPhotoProvider} and builds a system camera {@link Intent}
     * writing full-resolution output via {@link MediaStore#EXTRA_OUTPUT}.
     */
    public static CaptureRequest createCameraCaptureRequest(Context context) throws IOException {
        if (context == null) {
            throw new IllegalArgumentException("Context must not be null");
        }
        File tempFile = LocalPhotoProvider.createTempPhotoFile(context, "ocr_", ".jpg");
        Uri photoUri = LocalPhotoProvider.getUriForFile(context, tempFile);

        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(context.getContentResolver(), "ocr_photo", photoUri));
        return new CaptureRequest(intent, tempFile, photoUri);
    }

    /**
     * Decodes a captured photo file safely with {@code inSampleSize}, corrects EXIF orientation,
     * scales proportionally to long edge &lt;= 1600px, and encodes as JPEG 85%.
     */
    public static byte[] encodePhotoForOcr(File photoFile) throws IOException {
        return encodePhotoForOcr(photoFile, DEFAULT_MAX_LONG_EDGE_PX, DEFAULT_JPEG_QUALITY);
    }

    public static byte[] encodePhotoForOcr(File photoFile, int maxLongEdgePx, int jpegQuality) throws IOException {
        if (photoFile == null || !photoFile.exists() || photoFile.length() == 0L) {
            throw new IOException("拍照图片文件不存在或为空");
        }
        int targetLongEdge = Math.max(256, maxLongEdgePx);
        int quality = Math.max(40, Math.min(100, jpegQuality));

        int orientation = readExifOrientation(photoFile);

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(photoFile.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("无法解析图片尺寸，请重新拍照");
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetLongEdge);
        decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap decoded = BitmapFactory.decodeFile(photoFile.getAbsolutePath(), decodeOpts);
        if (decoded == null) {
            throw new IOException("图片解码失败，请重新拍照");
        }
        return transformAndCompress(decoded, orientation, targetLongEdge, quality);
    }

    /**
     * Decodes an image from a gallery {@link Uri} safely with {@code inSampleSize}, EXIF orientation correction,
     * proportional downscaling to &lt;= 1600px, and JPEG 85% encoding.
     */
    public static byte[] encodeUriForOcr(Context context, Uri imageUri) throws IOException {
        return encodeUriForOcr(context, imageUri, DEFAULT_MAX_LONG_EDGE_PX, DEFAULT_JPEG_QUALITY);
    }

    public static byte[] encodeUriForOcr(
            Context context,
            Uri imageUri,
            int maxLongEdgePx,
            int jpegQuality) throws IOException {
        if (context == null || imageUri == null) {
            throw new IllegalArgumentException("Context and imageUri must not be null");
        }
        int targetLongEdge = Math.max(256, maxLongEdgePx);
        int quality = Math.max(40, Math.min(100, jpegQuality));

        int orientation = readExifOrientation(context, imageUri);

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = context.getContentResolver().openInputStream(imageUri)) {
            if (is == null) {
                throw new IOException("无法打开选中的图片");
            }
            BitmapFactory.decodeStream(is, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("无法解析选中图片的尺寸");
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetLongEdge);
        decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap decoded;
        try (InputStream is = context.getContentResolver().openInputStream(imageUri)) {
            if (is == null) {
                throw new IOException("无法读取选中的图片");
            }
            decoded = BitmapFactory.decodeStream(is, null, decodeOpts);
        }
        if (decoded == null) {
            throw new IOException("选中图片解码失败");
        }
        return transformAndCompress(decoded, orientation, targetLongEdge, quality);
    }

    /**
     * Safely deletes a single temporary photo file.
     */
    public static boolean cleanupTempFile(File file) {
        if (file == null || !file.exists()) {
            return false;
        }
        return file.delete();
    }

    /**
     * Deletes temporary photos in {@link LocalPhotoProvider#getPhotosDir(Context)} older than {@code maxAgeMs}.
     * Pass {@code maxAgeMs <= 0} to delete all cached temp photos.
     */
    public static int cleanupOldPhotos(Context context, long maxAgeMs) {
        if (context == null) {
            return 0;
        }
        File dir = LocalPhotoProvider.getPhotosDir(context);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return 0;
        }
        long now = System.currentTimeMillis();
        int deleted = 0;
        for (File f : files) {
            if (f != null && f.isFile()) {
                if (maxAgeMs <= 0L || (now - f.lastModified()) >= maxAgeMs) {
                    if (f.delete()) {
                        deleted++;
                    }
                }
            }
        }
        return deleted;
    }

    private static byte[] transformAndCompress(
            Bitmap decoded,
            int exifOrientation,
            int targetLongEdge,
            int jpegQuality) throws IOException {
        Bitmap transformed = null;
        try {
            int srcW = decoded.getWidth();
            int srcH = decoded.getHeight();
            boolean swapAxes = exifOrientation == ExifInterface.ORIENTATION_ROTATE_90
                    || exifOrientation == ExifInterface.ORIENTATION_ROTATE_270
                    || exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE
                    || exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE;
            int logicalW = swapAxes ? srcH : srcW;
            int logicalH = swapAxes ? srcW : srcH;
            int logicalLong = Math.max(logicalW, logicalH);

            Matrix matrix = new Matrix();
            boolean hasTransform = applyExifMatrix(matrix, exifOrientation);
            if (logicalLong > targetLongEdge) {
                float scale = (float) targetLongEdge / (float) logicalLong;
                matrix.postScale(scale, scale);
                hasTransform = true;
            }

            Bitmap outputBitmap = decoded;
            if (hasTransform) {
                transformed = Bitmap.createBitmap(decoded, 0, 0, srcW, srcH, matrix, true);
                outputBitmap = transformed;
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            boolean ok = outputBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos);
            if (!ok) {
                throw new IOException("JPEG 压缩编码失败");
            }
            return baos.toByteArray();
        } finally {
            if (transformed != null && transformed != decoded && !transformed.isRecycled()) {
                transformed.recycle();
            }
            if (!decoded.isRecycled()) {
                decoded.recycle();
            }
        }
    }

    private static int calculateInSampleSize(int width, int height, int maxLongEdgePx) {
        int longEdge = Math.max(width, height);
        int sampleSize = 1;
        while ((longEdge / (sampleSize * 2)) >= maxLongEdgePx) {
            sampleSize *= 2;
        }
        return Math.max(1, sampleSize);
    }

    private static int readExifOrientation(File file) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static int readExifOrientation(Context context, Uri uri) {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return ExifInterface.ORIENTATION_NORMAL;
            }
            ExifInterface exif = new ExifInterface(is);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static boolean applyExifMatrix(Matrix matrix, int orientation) {
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                return true;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setRotate(180f);
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                return true;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90f);
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90f);
                return true;
            case ExifInterface.ORIENTATION_NORMAL:
            case ExifInterface.ORIENTATION_UNDEFINED:
            default:
                return false;
        }
    }
}
