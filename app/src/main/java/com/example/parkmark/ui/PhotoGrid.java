package com.example.parkmark.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.parkmark.data.ParkingPhotos;
import com.example.parkmark.util.PhotoStorage;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.IntConsumer;

// Display every selected photo with a removal action and one clearly marked add tile.
public final class PhotoGrid {
    private static final ExecutorService IMAGES = Executors.newSingleThreadExecutor();
    private PhotoGrid() { }
    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
    // Build photo tiles and the add button for the current screen.
    public static void render(Activity activity, LinearLayout grid, List<String> sources,
            boolean enabled, Runnable add, IntConsumer remove, IntConsumer select) {
        grid.removeAllViews();
        int tiles = sources.size() + (add != null && sources.size() < ParkingPhotos.MAX ? 1 : 0);
        LinearLayout row = null;
        for (int i = 0; i < tiles; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(activity);
                grid.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            FrameLayout tile = new FrameLayout(activity);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(activity, 116), 1f);
            size.setMargins(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3));
            row.addView(tile, size);
            if (i == sources.size()) {
                MaterialButton plus = new MaterialButton(activity);
                plus.setText("+\nAdd photo"); plus.setTextSize(18); plus.setAllCaps(false);
                plus.setContentDescription("Add photo from camera or gallery");
                plus.setEnabled(enabled);
                plus.setOnClickListener(v -> add.run());
                tile.addView(plus, new FrameLayout.LayoutParams(-1, -1));
            } else {
                final int index = i;
                String source = sources.get(i);
                ImageView image = new ImageView(activity);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(Color.rgb(235, 237, 239));
                image.setContentDescription("Parking photo " + (i + 1));
                tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
                load(activity, image, source);
                image.setOnClickListener(v -> {
                    if (!enabled) return;
                    select.accept(index);
                    ImageView full = new ImageView(activity);
                    full.setAdjustViewBounds(true); full.setMinimumHeight(dp(activity, 240));
                    full.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    load(activity, full, source);
                    new MaterialAlertDialogBuilder(activity).setTitle("Photo " + (index + 1))
                            .setView(full).setPositiveButton("Close", null).show();
                });
                if (remove == null) continue; // The saved parking summary is read-only.
                MaterialButton delete = new MaterialButton(activity);
                delete.setText("×"); delete.setTextSize(22); delete.setPadding(0, 0, 0, 0);
                delete.setMinWidth(0); delete.setMinimumWidth(0);
                delete.setContentDescription("Remove photo " + (i + 1));
                delete.setEnabled(enabled);
                delete.setOnClickListener(v -> remove.accept(index));
                FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(activity, 48), dp(activity, 48), Gravity.TOP | Gravity.END);
                tile.addView(delete, corner);
            }
        }
        // Keep the last row aligned with the first without squeezing or stretching thumbnails.
        if (row != null) for (int i = tiles % 3; i > 0 && i < 3; i++)
            row.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));
    }
    // Decode thumbnails off the UI thread.
    private static void load(Activity activity, ImageView image, String source) {
        image.setTag(source);
        IMAGES.execute(() -> {
            try {
                Bitmap bitmap = PhotoStorage.decode(activity.getApplicationContext(), source, 1024);
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && source.equals(image.getTag())) image.setImageBitmap(bitmap);
                    else bitmap.recycle();
                });
            } catch (Exception ignored) {
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed()) {
                        image.setImageResource(android.R.drawable.ic_menu_report_image);
                        image.setContentDescription("Photo unavailable; remove it and add another image");
                    }
                });
            }
        });
    }
}
