package com.wlzw.toolbox.uvc;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 截图落到系统相册（Pictures/FieldMonitor）。
 */
public final class BitmapSaver {

    private BitmapSaver() {
    }

    public static String save(Context context, Bitmap bitmap) {
        String name = "Monitor_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, buffer);
        byte[] bytes = buffer.toByteArray();

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/FieldMonitor");
                Uri uri = context.getContentResolver()
                        .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    return null;
                }
                OutputStream out = context.getContentResolver().openOutputStream(uri);
                if (out == null) {
                    return null;
                }
                out.write(bytes);
                out.close();
                return uri.toString();
            }

            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "FieldMonitor");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            File file = new File(dir, name);
            FileOutputStream out = new FileOutputStream(file);
            out.write(bytes);
            out.close();
            return file.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }
}
