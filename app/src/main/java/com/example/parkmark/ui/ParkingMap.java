package com.example.parkmark.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.example.parkmark.data.LegacyParkingImporter;
import com.example.parkmark.data.ParkingLocation;
import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;

// Keep one MapView lifecycle tied to the activity, even when bottom-navigation replaces a page.
public final class ParkingMap {
    private final AppCompatActivity activity;
    private MapView view;
    private GoogleMap map;
    private boolean started;
    private boolean resumed;
    private ParkingLocation location;
    private CancellationTokenSource navigationRequest;
    private long shownId = -1;
    private double shownLatitude = Double.NaN;
    private double shownLongitude = Double.NaN;

    public ParkingMap(AppCompatActivity activity) { this.activity = activity; }

    // Create the map preview or explain why it is unavailable.
    public void attach(FrameLayout container, ParkingLocation location) {
        this.location = location;
        if (!configured()) {
            TextView message = new TextView(activity);
            message.setGravity(Gravity.CENTER);
            message.setPadding(32, 32, 32, 120);
            message.setText("Map preview is unavailable. You can still save parking and use Navigate to Car.");
            container.addView(message, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        view = new MapView(activity);
        container.addView(view, new FrameLayout.LayoutParams(-1, -1));
        view.onCreate(null);
        if (activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) start();
        if (activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) resume();
        MapView attached = view;
        view.getMapAsync(ready -> {
            if (view != attached) return;
            map = ready;
            map.getUiSettings().setZoomControlsEnabled(true);
            map.getUiSettings().setMapToolbarEnabled(false);
            update(this.location);
        });
    }

    // An absent API key leaves navigation available instead of crashing when the map opens.
    private boolean configured() {
        try {
            Bundle metadata = activity.getPackageManager().getApplicationInfo(
                    activity.getPackageName(), PackageManager.GET_META_DATA).metaData;
            return metadata != null && !metadata.getString("com.google.android.geo.API_KEY", "").trim().isEmpty();
        } catch (PackageManager.NameNotFoundException error) { return false; }
    }

    // Move the map marker to the saved parking spot.
    public void update(ParkingLocation current) {
        location = current;
        if (map == null) return;
        try { map.setMyLocationEnabled(hasLocationPermission()); } catch (SecurityException ignored) { }
        if (current == null) {
            map.clear();
            shownId = -1;
            return;
        }
        LatLng target = new LatLng(current.latitude, current.longitude);
        map.clear();
        com.google.android.gms.maps.model.Marker marker = map.addMarker(new MarkerOptions()
                .position(target).title("Your parked car").snippet(current.address));
        if (marker != null) marker.showInfoWindow();
        if (shownId != current.id || shownLatitude != current.latitude || shownLongitude != current.longitude)
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 17f));
        shownId = current.id; shownLatitude = current.latitude; shownLongitude = current.longitude;
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(activity,
                Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    // Use the device's current location as the starting point, not the saved parking location
    // or an external Maps app's possibly stale estimate. Do not modify the saved parking.
    public void navigate(ParkingLocation destination) {
        if (destination == null) {
            Toast.makeText(activity, "Save a parking location first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (navigationRequest != null) return;
        if (!hasLocationPermission()) {
            openDirections(destination, null);
            return;
        }
        CancellationTokenSource pending = new CancellationTokenSource();
        navigationRequest = pending;
        Toast.makeText(activity, "Finding your current location…", Toast.LENGTH_SHORT).show();
        try {
            CurrentLocationRequest request = new CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setMaxUpdateAgeMillis(10_000)
                    .setDurationMillis(8_000)
                    .build();
            LocationServices.getFusedLocationProviderClient(activity)
                    .getCurrentLocation(request, pending.getToken())
                    .addOnSuccessListener(activity, origin -> finishNavigation(pending, destination, origin))
                    .addOnFailureListener(activity, error -> finishNavigation(pending, destination, null));
        } catch (SecurityException error) {
            finishNavigation(pending, destination, null);
        }
    }

    // Ignore stale GPS results before opening directions.
    private void finishNavigation(CancellationTokenSource pending, ParkingLocation destination, Location origin) {
        if (pending != navigationRequest || activity.isDestroyed() || activity.isFinishing()) return;
        navigationRequest = null;
        openDirections(destination, origin);
    }

    private static boolean validOrigin(Location origin) {
        return origin != null && LegacyParkingImporter.validCoordinates(origin.getLatitude(), origin.getLongitude());
    }

    // Maps URLs are supported by the native app and by a browser, without an extra Directions API key.
    static Uri directionsUri(ParkingLocation destination, Location origin) {
        Uri.Builder builder = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
                .appendQueryParameter("api", "1")
                .appendQueryParameter("destination", destination.latitude + "," + destination.longitude)
                .appendQueryParameter("travelmode", "walking");
        if (validOrigin(origin)) {
            builder.appendQueryParameter("origin", origin.getLatitude() + "," + origin.getLongitude())
                    .appendQueryParameter("dir_action", "navigate");
        }
        return builder.build();
    }

    private void openDirections(ParkingLocation destination, Location origin) {
        if (!validOrigin(origin)) {
            Toast.makeText(activity, "Current GPS location unavailable. Choose your starting point in Google Maps.", Toast.LENGTH_LONG).show();
        }
        Uri uri = directionsUri(destination, origin);
        Intent intent = new Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps");
        try { activity.startActivity(intent); }
        catch (ActivityNotFoundException missingMaps) {
            try { activity.startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
            catch (ActivityNotFoundException missingBrowser) {
                Toast.makeText(activity, "Install Google Maps or a browser to open directions.", Toast.LENGTH_LONG).show();
            }
        }
    }

    public void start() { if (view != null && !started) { view.onStart(); started = true; } }
    public void resume() { if (view != null && !resumed) { view.onResume(); resumed = true; } }
    public void pause() { if (view != null && resumed) { view.onPause(); resumed = false; } }
    // Stop map updates and cancel a pending navigation request.
    public void stop() {
        if (navigationRequest != null) {
            navigationRequest.cancel();
            navigationRequest = null;
        }
        pause();
        if (view != null && started) { view.onStop(); started = false; }
    }
    public void destroy() { stop(); if (view != null) view.onDestroy(); view = null; map = null; shownId = -1; }
    public void lowMemory() { if (view != null) view.onLowMemory(); }
}
