package com.example.parkmark;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.location.Address;
import android.location.Geocoder;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.example.parkmark.data.*;
import com.example.parkmark.ui.FormDialog;
import com.example.parkmark.util.PhotoStorage;
import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Collect a draft first. The previous parking remains current until Save Parking succeeds.
public class ParkingRegistrationActivity extends AppCompatActivity {
    private static final java.util.concurrent.ExecutorService GEOCODING = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final ArrayList<String> sources = new ArrayList<>();
    private boolean hasCoordinates;
    private double latitude, longitude;
    private File cameraFile;
    private CancellationTokenSource request;
    private boolean locating;
    private Submission submission;

    // Keep a pending commit alive across activity recreation and prevent duplicate saves.
    public static class Submission extends ViewModel {
        public boolean saving;
        public final MutableLiveData<Boolean> result = new MutableLiveData<>();
    }

    private final ActivityResultLauncher<String[]> permission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), ignored -> {
                if (hasPermission()) locate(); else manualCoordinates();
            });
    private final ActivityResultLauncher<String[]> picker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException ignored) { /* Access is still usable during this session. */ }
                addDraftPhoto(uri.toString());
            });
    private final ActivityResultLauncher<Uri> camera = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), success -> {
                if (cameraFile == null) return;
                if (success) { addDraftPhoto(Uri.fromFile(cameraFile).toString()); }
                else cameraFile.delete();
            });

    // Show location, optional photos and details before the final confirmation button.
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        submission = new ViewModelProvider(this).get(Submission.class);
        setContentView(R.layout.activity_parking_form);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ((TextView) findViewById(R.id.registrationTitle)).setText("New parking");
        findViewById(R.id.bottomNavigation).setVisibility(View.GONE);
        findViewById(R.id.menuButton).setOnClickListener(v -> cancel());
        findViewById(R.id.menuButton).setContentDescription("Cancel registration");
        for (int id : new int[]{R.id.previousPhotoButton, R.id.nextPhotoButton, R.id.photoRetentionButton,
                R.id.removePhotoButton, R.id.endParkingButton}) findViewById(id).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.saveNotesButton)).setText("Save Parking");
        ((TextView) findViewById(R.id.updateLocationButton)).setText("Set location");
        findViewById(R.id.updateLocationButton).setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this).setTitle("Parking location")
                        .setItems(new String[]{"Use phone GPS", "Enter coordinates"}, (d, which) -> {
                            if (which == 0) requestLocation(); else manualCoordinates();
                        }).show());
        findViewById(R.id.selectPhotoButton).setOnClickListener(v -> {
            if (!canAddPhoto()) return;
            try { picker.launch(new String[]{"image/*"}); }
            catch (ActivityNotFoundException error) { message("No photo picker is installed."); }
        });
        findViewById(R.id.takePhotoButton).setOnClickListener(v -> takePhoto());
        findViewById(R.id.saveNotesButton).setOnClickListener(v -> save());
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { cancel(); }
        });
        if (saved != null) {
            hasCoordinates = saved.getBoolean("coordinates");
            latitude = saved.getDouble("lat"); longitude = saved.getDouble("lon");
            ArrayList<String> restored = saved.getStringArrayList("photos");
            if (restored != null) sources.addAll(restored);
            String path = saved.getString("camera");
            if (path != null) cameraFile = new File(path);
        }
        updateLocationText(); preview();
        submission.result.observe(this, success -> {
            if (success == null) return;
            if (success) { setResult(RESULT_OK); finish(); }
            else { message("Could not save parking. Your previous parking was kept. Please try again."); busy(false); }
        });
        busy(submission.saving);
        if (saved == null) {
            if (getIntent().getBooleanExtra("manual", false)) manualCoordinates();
            else requestLocation();
        } else if (saved.getBoolean("locating") && !submission.saving) {
            requestLocation();
        }
    }

    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private String input(int id) { return ((EditText) findViewById(id)).getText().toString().trim(); }
    private void updateLocationText() {
        ((TextView) findViewById(R.id.parkingAddressText)).setText(locating ? "Finding your location…"
                : hasCoordinates ? String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
                : "Choose a location before saving.");
    }
    private boolean hasPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private void requestLocation() {
        if (hasPermission()) locate();
        else permission.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
    }

    // GPS only updates the draft. Manual entry also works when permission or GPS is unavailable.
    private void locate() {
        if (request != null) request.cancel();
        request = new CancellationTokenSource();
        CancellationTokenSource pending = request;
        locating = true; updateLocationText();
        try {
            CurrentLocationRequest options = new CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY).setMaxUpdateAgeMillis(0).setDurationMillis(20_000).build();
            LocationServices.getFusedLocationProviderClient(this).getCurrentLocation(options, request.getToken())
                    // A camera or gallery can temporarily stop the form; keep the GPS result.
                    .addOnSuccessListener(location -> {
                        if (isDestroyed() || isFinishing() || pending != request || submission.saving) return;
                        locating = false;
                        if (location != null && LegacyParkingImporter.validCoordinates(location.getLatitude(), location.getLongitude())) {
                            latitude = location.getLatitude(); longitude = location.getLongitude(); hasCoordinates = true;
                        }
                        else message("GPS unavailable. Use Set location to enter coordinates.");
                        updateLocationText();
                    }).addOnFailureListener(error -> {
                        if (isDestroyed() || isFinishing() || pending != request || submission.saving) return;
                        locating = false; updateLocationText();
                        message("GPS unavailable. Use Set location to enter coordinates.");
                    });
        } catch (SecurityException error) { locating = false; updateLocationText(); manualCoordinates(); }
    }
    private void manualCoordinates() {
        if (request != null) request.cancel();
        request = null; locating = false;
        FormDialog form = new FormDialog(this);
        int type = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        EditText lat = form.field("Latitude", hasCoordinates ? Double.toString(latitude) : "", type, 20);
        EditText lon = form.field("Longitude", hasCoordinates ? Double.toString(longitude) : "", type, 20);
        form.show("Parking location", "Use location", () -> {
            try {
                double a = Double.parseDouble(lat.getText().toString().trim());
                double b = Double.parseDouble(lon.getText().toString().trim());
                if (!LegacyParkingImporter.validCoordinates(a, b)) throw new NumberFormatException();
                latitude = a; longitude = b; hasCoordinates = true; updateLocationText(); return true;
            } catch (NumberFormatException error) { lat.setError("Enter valid coordinates."); return false; }
        });
        updateLocationText();
    }

    // Camera files are temporary until the final transaction copies and associates the images.
    private void takePhoto() {
        if (!canAddPhoto()) return;
        try {
            File folder = new File(getCacheDir(), "camera");
            if (!folder.exists() && !folder.mkdirs()) throw new java.io.IOException();
            cameraFile = File.createTempFile("draft-", ".jpg", folder);
            camera.launch(FileProvider.getUriForFile(this, getPackageName() + ".files", cameraFile));
        } catch (Exception error) { message("Camera unavailable. Use Choose Photo instead."); }
    }
    // Enforce the cap again when a picker result returns, not only when it is opened.
    private boolean canAddPhoto() {
        if (submission.saving) return false;
        if (sources.size() < ParkingPhotos.MAX) return true;
        message("Maximum of 5 photos per parking spot. Remove one to add another.");
        return false;
    }
    private void addDraftPhoto(String source) {
        if (!canAddPhoto()) {
            if (source.startsWith("file:")) new File(Uri.parse(source).getPath()).delete();
            return;
        }
        sources.add(source); preview();
    }
    private void addPhoto() {
        if (!canAddPhoto()) return;
        new MaterialAlertDialogBuilder(this).setTitle("Add parking photo")
                .setItems(new String[]{"Take photo", "Choose from gallery"}, (d, which) -> {
                    if (which == 0) takePhoto(); else findViewById(R.id.selectPhotoButton).performClick();
                }).show();
    }
    private void preview() {
        ((TextView) findViewById(R.id.photoCountText)).setText(sources.size() + " / 5 photos"
                + (sources.size() >= ParkingPhotos.MAX ? " • Limit reached" : " • Tap + to add"));
        com.example.parkmark.ui.PhotoGrid.render(this, findViewById(R.id.photoGrid), sources,
                !submission.saving, this::addPhoto, index -> {
                    if (submission.saving) return;
                    String removed = sources.remove(index);
                    if (removed.startsWith("file:")) new File(Uri.parse(removed).getPath()).delete();
                    preview();
                }, index -> { });
    }
    private void busy(boolean value) {
        for (int id : new int[]{R.id.saveNotesButton, R.id.updateLocationButton, R.id.selectPhotoButton,
                R.id.takePhotoButton, R.id.garageNameInput, R.id.levelInput, R.id.spotInput, R.id.notesInput})
            findViewById(id).setEnabled(!value);
        ((TextView) findViewById(R.id.saveNotesButton)).setText(value ? "Saving…" : "Save Parking");
        preview();
    }

    // Import photos first, then atomically replace current parking with the complete session.
    private void save() {
        if (submission.saving) return;
        if (sources.size() > ParkingPhotos.MAX) { message("Remove photos until there are at most 5."); return; }
        if (!hasCoordinates || !LegacyParkingImporter.validCoordinates(latitude, longitude)) { message("Set a valid location before saving."); return; }
        if (request != null) request.cancel();
        locating = false;
        ParkingLocation parking = new ParkingLocation();
        parking.latitude = latitude; parking.longitude = longitude;
        parking.address = String.format(Locale.US, "%.6f, %.6f", latitude, longitude);
        parking.garageName = input(R.id.garageNameInput);
        parking.garageLevel = input(R.id.levelInput); parking.parkingSpot = input(R.id.spotInput);
        parking.notes = input(R.id.notesInput); parking.savedAt = System.currentTimeMillis();
        ArrayList<String> selected = new ArrayList<>(sources);
        Submission pending = submission;
        pending.result.setValue(null); pending.saving = true; busy(true);
        android.content.Context context = getApplicationContext();
        ParkRepository.IO.execute(() -> {
            ArrayList<String> copies = new ArrayList<>();
            try {
                for (String source : selected) copies.add(PhotoStorage.importPhoto(context, Uri.parse(source)));
                ParkRepository.get(context).change(dao -> {
                    LegacyParkingImporter.migrate(dao, context.getSharedPreferences("ParkMarkParking", MODE_PRIVATE));
                    dao.endCurrent();
                    parking.id = dao.insertLocation(parking);
                    for (String path : copies) {
                        ParkingPhoto photo = new ParkingPhoto();
                        photo.locationId = parking.id; photo.uri = path; photo.createdAt = parking.savedAt;
                        ParkingPhotos.insert(dao, photo);
                    }
                }, error -> {
                    if (error != null) for (String path : copies) PhotoStorage.delete(context, path);
                    pending.saving = false; pending.result.setValue(error == null);
                    if (error == null) resolveAddress(context, parking);
                });
            } catch (Exception error) {
                for (String path : copies) PhotoStorage.delete(context, path);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    pending.saving = false; pending.result.setValue(false);
                });
            }
        });
    }

    // Reverse geocoding is optional and never blocks the final save or replaces newer coordinates.
    @SuppressWarnings("deprecation")
    private static void resolveAddress(android.content.Context context, ParkingLocation parking) {
        GEOCODING.execute(() -> {
            try {
                List<Address> addresses = new Geocoder(context, Locale.getDefault())
                        .getFromLocation(parking.latitude, parking.longitude, 1);
                if (addresses == null || addresses.isEmpty()) return;
                String address = addresses.get(0).getAddressLine(0);
                if (address == null) return;
                ParkRepository.get(context).change(dao -> {
                    ParkingLocation saved = dao.location(parking.id);
                    if (saved != null && saved.latitude == parking.latitude && saved.longitude == parking.longitude) {
                        saved.address = address; dao.updateLocation(saved);
                    }
                }, null);
            } catch (Exception ignored) { /* Coordinates remain available offline. */ }
        });
    }
    private void cancel() {
        if (submission.saving) { message("Please wait for parking to finish saving."); return; }
        new MaterialAlertDialogBuilder(this).setTitle("Discard this parking?")
                .setMessage("Your current parking will stay unchanged.")
                .setNegativeButton("Keep editing", null).setPositiveButton("Discard", (d, w) -> finish()).show();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("locating", locating);
        out.putBoolean("coordinates", hasCoordinates); out.putDouble("lat", latitude); out.putDouble("lon", longitude);
        out.putStringArrayList("photos", sources);
        if (cameraFile != null) out.putString("camera", cameraFile.getAbsolutePath());
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() {
        if (request != null) request.cancel();
        if (isFinishing() && !submission.saving) {
            for (String source : sources) if (source.startsWith("file:")) new File(Uri.parse(source).getPath()).delete();
            if (cameraFile != null) cameraFile.delete();
        }
        super.onDestroy();
    }
}
