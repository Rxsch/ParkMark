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
        ((EditText) activity.findViewById(R.id.levelInput)).setText("3");
        tab(R.id.navHome);
        flush();
        String summary = ((TextView) activity.findViewById(R.id.parkingDetailsText)).getText().toString();
        assertTrue(summary.contains("Near the elevator"));
        assertTrue(summary.contains("Level 3"));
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
        ActivityController<ParkingRegistrationActivity> form = Robolectric
                .buildActivity(ParkingRegistrationActivity.class).create(draft).start().resume().visible();
        try {
            assertEquals("Previous garage", ParkRepository.get(activity).state().getValue().current.address);
            ParkingRegistrationActivity editor = form.get();
            ((EditText) editor.findViewById(R.id.levelInput)).setText("2");
            ((EditText) editor.findViewById(R.id.notesInput)).setText("Near elevator");
            editor.findViewById(R.id.saveNotesButton).performClick();
            flush(); flush();
            ParkingState saved = ParkRepository.get(activity).state().getValue();
            assertEquals(2, saved.locations.size());
            assertEquals("2", saved.current.garageLevel);
            assertEquals("Near elevator", saved.current.notes);
            assertEquals(28.6024, saved.current.latitude, 0.000001);
            assertTrue(editor.isFinishing());
            tab(R.id.navHome);
            assertTrue(((TextView) activity.findViewById(R.id.parkingDetailsText)).getText().toString().contains("Near elevator"));
            tab(R.id.navParking);
            assertNull(activity.findViewById(R.id.notesInput));
            assertTrue(((TextView) activity.findViewById(R.id.parkingSummaryText)).getText().toString().contains("Near elevator"));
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
}
