package com.example.parkmark;

import android.os.Looper;
import android.widget.EditText;
import android.widget.TextView;
import com.example.parkmark.data.*;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

// Drive the actual activity through tab changes and verify its database-backed state.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ParkingFlowTest {
    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    private void flush() throws Exception {
        ParkRepository.IO.submit(() -> { }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    @Before public void launch() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
        flush();
    }
    @After public void close() throws Exception {
        controller.pause().stop().destroy();
        flush();
    }
    private void tab(int id) {
        ((BottomNavigationView) activity.findViewById(R.id.bottomNavigation)).setSelectedItemId(id);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void emptyTabsAreSafeAndShowNoFictitiousParking() throws Exception {
        assertEquals(android.view.View.GONE, activity.findViewById(R.id.viewParkingButton).getVisibility());
        assertEquals("No parking location saved", ((TextView) activity.findViewById(R.id.addressText)).getText().toString());
        tab(R.id.navParking);
        assertFalse(activity.findViewById(R.id.editParkingButton).isEnabled());
        tab(R.id.navMap);
        assertFalse(activity.findViewById(R.id.navigateButton).isEnabled());
        tab(R.id.navTimer);
        assertFalse(activity.findViewById(R.id.cancelTimerButton).isEnabled());
    }

    @Test public void notesAndLevelSurviveTabChangesAndCanBeCleared() throws Exception {
        ParkRepository.get(activity).change(dao -> {
            ParkingLocation location = new ParkingLocation();
            location.latitude = 28.6; location.longitude = -81.2;
            location.address = "Garage A"; location.savedAt = System.currentTimeMillis();
            dao.insertLocation(location);
        }, null);
        flush();
        tab(R.id.navParking);
        activity.findViewById(R.id.editParkingButton).performClick();
        ((EditText) activity.findViewById(R.id.notesInput)).setText("Near the elevator");
        ((EditText) activity.findViewById(R.id.garageNameInput)).setText("Garage B");
        ((EditText) activity.findViewById(R.id.levelInput)).setText("3");
        tab(R.id.navHome);
        flush();
        String summary = ((TextView) activity.findViewById(R.id.parkingDetailsText)).getText().toString();
        assertTrue(summary.contains("Near the elevator"));
        assertTrue(summary.contains("Garage: Garage B"));
        assertTrue(summary.contains("Level: 3"));
        tab(R.id.navParking);
        activity.findViewById(R.id.editParkingButton).performClick();
        ((EditText) activity.findViewById(R.id.notesInput)).setText("");
        activity.findViewById(R.id.saveNotesButton).performClick();
        flush();
        tab(R.id.navHome);
        assertFalse(((TextView) activity.findViewById(R.id.parkingDetailsText)).getText().toString().contains("Near the elevator"));
    }
    // Merely opening a draft must not replace the existing parking session.
    @Test public void registrationCommitsOnlyAfterConfirmation() throws Exception {
        ParkRepository.get(activity).change(dao -> {
            ParkingLocation old = new ParkingLocation();
            old.address = "Previous garage"; old.savedAt = 1;
            dao.insertLocation(old);
        }, null);
        flush();
        android.os.Bundle draft = new android.os.Bundle();
        draft.putBoolean("coordinates", true);
        draft.putDouble("lat", 28.6024); draft.putDouble("lon", -81.2001);
        java.io.File source = java.io.File.createTempFile("parking-photo-", ".jpg", activity.getCacheDir());
        android.graphics.Bitmap photo = android.graphics.Bitmap.createBitmap(160, 100, android.graphics.Bitmap.Config.ARGB_8888);
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(source)) {
            assertTrue(photo.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, stream));
        } finally { photo.recycle(); }
        java.util.ArrayList<String> sources = new java.util.ArrayList<>();
        sources.add(android.net.Uri.fromFile(source).toString());
        draft.putStringArrayList("photos", sources);
        ActivityController<ParkingRegistrationActivity> form = Robolectric
                .buildActivity(ParkingRegistrationActivity.class).create(draft).start().resume().visible();
        try {
            assertEquals("Previous garage", ParkRepository.get(activity).state().getValue().current.address);
            ParkingRegistrationActivity editor = form.get();
            ((EditText) editor.findViewById(R.id.garageNameInput)).setText("Garage C");
            ((EditText) editor.findViewById(R.id.levelInput)).setText("2");
            ((EditText) editor.findViewById(R.id.notesInput)).setText("Near elevator");
            editor.findViewById(R.id.saveNotesButton).performClick();
            flush(); flush();
            ParkingState saved = ParkRepository.get(activity).state().getValue();
            assertEquals(2, saved.locations.size());
            assertEquals("Garage C", saved.current.garageName);
            assertEquals("2", saved.current.garageLevel);
            assertEquals("Near elevator", saved.current.notes);
            assertEquals(28.6024, saved.current.latitude, 0.000001);
            assertEquals(1, saved.photos.size());
            assertEquals(saved.current.id, saved.photos.get(0).locationId);
            assertTrue(new java.io.File(activity.getFilesDir(), saved.photos.get(0).uri).exists());
            assertTrue(editor.isFinishing());
            tab(R.id.navHome);
            assertTrue(((TextView) activity.findViewById(R.id.parkingDetailsText)).getText().toString().contains("Near elevator"));
            assertTrue(((TextView) activity.findViewById(R.id.viewParkingButton)).getText().toString().contains("1 photo"));
            tab(R.id.navParking);
            assertNull(activity.findViewById(R.id.notesInput));
            assertTrue(((TextView) activity.findViewById(R.id.parkingSummaryText)).getText().toString().contains("Near elevator"));
        } finally { form.pause().stop().destroy(); }
    }

    @Test public void garageFieldsHaveSimpleLabels() {
        assertEquals("Garage name", activity.getString(R.string.garage_name));
        assertEquals("Garage level", activity.getString(R.string.garage_level));
    }

    @Test public void registrationUsesGpsDirectlyAndRequiresLocationBeforeSaving() throws Exception {
        int before = ParkRepository.get(activity).state().getValue().locations.size();
        ActivityController<ParkingRegistrationActivity> form = Robolectric
                .buildActivity(ParkingRegistrationActivity.class).create(new android.os.Bundle()).start().resume();
        try {
            ParkingRegistrationActivity editor = form.get();
            Shadows.shadowOf(editor.getApplication()).denyPermissions(
                    android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION);
            android.app.Dialog previousDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            editor.findViewById(R.id.updateLocationButton).performClick();
            // The button should request GPS permission directly, not show a coordinate-entry dialog.
            assertSame(previousDialog, org.robolectric.shadows.ShadowDialog.getLatestDialog());
            editor.findViewById(R.id.saveNotesButton).performClick();
            flush();
            assertEquals(before, ParkRepository.get(activity).state().getValue().locations.size());
            assertFalse(editor.isFinishing());
        } finally { form.pause().stop().destroy(); }
    }

    // Leaving an unfinished form preserves both the current session and its history.
    @Test public void abandonedRegistrationDoesNotCreateParking() throws Exception {
        android.os.Bundle draft = new android.os.Bundle();
        draft.putBoolean("coordinates", true);
        draft.putDouble("lat", 28.6); draft.putDouble("lon", -81.2);
        int before = ParkRepository.get(activity).state().getValue().locations.size();
        ActivityController<ParkingRegistrationActivity> form = Robolectric
                .buildActivity(ParkingRegistrationActivity.class).create(draft).start().resume();
        form.get().finish();
        form.pause().stop().destroy();
        flush();
        assertEquals(before, ParkRepository.get(activity).state().getValue().locations.size());
    }
    // A returned picker result cannot bypass the draft limit; removing a tile frees a slot.
    @Test public void photoDraftShowsEveryTileAndEnforcesFivePhotoLimit() throws Exception {
        android.os.Bundle draft = new android.os.Bundle();
        draft.putBoolean("coordinates", true);
        java.util.ArrayList<String> photos = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) photos.add("content://test/photo/" + i);
        draft.putStringArrayList("photos", photos);
        ActivityController<ParkingRegistrationActivity> form = Robolectric
                .buildActivity(ParkingRegistrationActivity.class).create(draft).start().resume();
        try {
            ParkingRegistrationActivity editor = form.get();
            android.widget.LinearLayout grid = editor.findViewById(R.id.photoGrid);
            assertEquals(2, grid.getChildCount());
            assertEquals("5 / 5 photos • Limit reached", ((TextView) editor.findViewById(R.id.photoCountText)).getText().toString());
            java.lang.reflect.Method add = ParkingRegistrationActivity.class.getDeclaredMethod("addDraftPhoto", String.class);
            add.setAccessible(true);
            add.invoke(editor, "content://test/photo/extra");
            assertTrue(((TextView) editor.findViewById(R.id.photoCountText)).getText().toString().startsWith("5 / 5"));
            android.widget.LinearLayout row = (android.widget.LinearLayout) grid.getChildAt(0);
            android.widget.FrameLayout first = (android.widget.FrameLayout) row.getChildAt(0);
            first.getChildAt(1).performClick();
            assertTrue(((TextView) editor.findViewById(R.id.photoCountText)).getText().toString().startsWith("4 / 5"));
            add.invoke(editor, "content://test/photo/replacement");
            assertTrue(((TextView) editor.findViewById(R.id.photoCountText)).getText().toString().startsWith("5 / 5"));
        } finally { form.pause().stop().destroy(); }
    }

    // Database writes also enforce the cap, including multiple queued camera/picker results.
    @Test public void existingParkingRejectsSixthPhotoAndAcceptsReplacement() throws Exception {
        long[] id = new long[1];
        ParkRepository.get(activity).change(dao -> {
            dao.endCurrent();
            ParkingLocation location = new ParkingLocation();
            id[0] = dao.insertLocation(location);
            for (int i = 0; i < 5; i++) {
                ParkingPhoto photo = new ParkingPhoto(); photo.locationId = id[0];
                photo.uri = "content://test/" + i; ParkingPhotos.insert(dao, photo);
            }
        }, null);
        flush();
        java.util.concurrent.atomic.AtomicReference<Exception> failure = new java.util.concurrent.atomic.AtomicReference<>();
        ParkRepository.get(activity).change(dao -> {
            ParkingPhoto photo = new ParkingPhoto(); photo.locationId = id[0];
            ParkingPhotos.insert(dao, photo);
        }, failure::set);
        flush();
        assertNotNull(failure.get());
        assertEquals(id[0], ParkRepository.get(activity).state().getValue().current.id);
        assertEquals(5, ParkRepository.get(activity).state().getValue().photos.size());
        ParkRepository.get(activity).change(dao -> {
            dao.deletePhoto(dao.photos(id[0]).get(0).id);
            ParkingPhoto replacement = new ParkingPhoto(); replacement.locationId = id[0];
            replacement.uri = "content://test/replacement"; ParkingPhotos.insert(dao, replacement);
        }, null);
        flush();
        assertEquals(5, ParkRepository.get(activity).state().getValue().photos.size());
        tab(R.id.navHome);
        TextView shortcut = activity.findViewById(R.id.viewParkingButton);
        assertEquals(android.view.View.VISIBLE, shortcut.getVisibility());
        assertTrue(shortcut.getText().toString().contains("5 photos"));
        shortcut.performClick();
        assertNotNull(activity.findViewById(R.id.editParkingButton));
        assertEquals("5 saved photos", ((TextView) activity.findViewById(R.id.photoCountText)).getText().toString());
        android.widget.LinearLayout grid = activity.findViewById(R.id.photoGrid);
        assertEquals(2, grid.getChildCount());
        android.widget.LinearLayout firstRow = (android.widget.LinearLayout) grid.getChildAt(0);
        android.widget.FrameLayout firstPhoto = (android.widget.FrameLayout) firstRow.getChildAt(0);
        assertEquals(1, firstPhoto.getChildCount()); // No remove button on the read-only summary.
    }

}
