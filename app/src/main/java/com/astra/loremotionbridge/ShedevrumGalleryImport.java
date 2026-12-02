package com.astra.loremotionbridge;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

/** Finds the first new gallery image created after the Shedevrum save flow began. */
public final class ShedevrumGalleryImport {
    private ShedevrumGalleryImport() {}

    public static long latestImageId(Context context) {
        if (context == null) return 0L;
        Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try (Cursor cursor = context.getContentResolver().query(
                collection,
                new String[]{MediaStore.Images.Media._ID},
                null, null,
                MediaStore.Images.Media._ID + " DESC")) {
            return cursor != null && cursor.moveToFirst() ? cursor.getLong(0) : 0L;
        } catch (SecurityException denied) {
            android.util.Log.w("ASTRA-SHEDEVRUM", "Gallery permission is not granted", denied);
            return -1L;
        } catch (Exception error) {
            android.util.Log.e("ASTRA-SHEDEVRUM", "Could not snapshot gallery", error);
            return 0L;
        }
    }

    public static Uri findNewImage(Context context, long previousMaxId) {
        if (context == null || previousMaxId < 0L) return null;
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.DATE_ADDED
        };
        String selection = MediaStore.Images.Media._ID + " > ?";
        String[] args = {String.valueOf(previousMaxId)};
        try (Cursor cursor = resolver.query(collection, projection, selection, args,
                MediaStore.Images.Media._ID + " DESC")) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            do {
                long id = cursor.getLong(0);
                int width = cursor.getInt(1);
                int height = cursor.getInt(2);
                if (width >= 128 && height >= 128) {
                    return Uri.withAppendedPath(collection, String.valueOf(id));
                }
            } while (cursor.moveToNext());
        } catch (SecurityException denied) {
            android.util.Log.w("ASTRA-SHEDEVRUM", "Gallery permission is not granted", denied);
        } catch (Exception error) {
            android.util.Log.e("ASTRA-SHEDEVRUM", "Could not find saved Shedevrum image", error);
        }
        return null;
    }
}

// Retry build after transient Maven Central rate limiting.
