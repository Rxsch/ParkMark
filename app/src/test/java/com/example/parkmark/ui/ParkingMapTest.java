package com.example.parkmark.ui;

import android.location.Location;
import android.net.Uri;
import com.example.parkmark.data.ParkingLocation;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ParkingMapTest {
    @Test public void directionsUseDeviceOriginAndSavedDestination() {
        ParkingLocation parking = new ParkingLocation();
        parking.latitude = 28.6024; parking.longitude = -81.2001;
        Location current = new Location("gps");
        current.setLatitude(28.6024); current.setLongitude(-81.205);
        Uri uri = ParkingMap.directionsUri(parking, current);
        assertEquals("1", uri.getQueryParameter("api"));
        assertEquals("28.6024,-81.2001", uri.getQueryParameter("destination"));
        assertEquals("28.6024,-81.205", uri.getQueryParameter("origin"));
        assertEquals("walking", uri.getQueryParameter("travelmode"));
        assertEquals("navigate", uri.getQueryParameter("dir_action"));
        assertEquals(-81.2001, parking.longitude, 0);
        assertEquals(28.6024, parking.latitude, 0);
    }

    @Test public void missingOriginFallsBackToGoogleMapsWithoutInventingCoordinates() {
        ParkingLocation parking = new ParkingLocation();
        parking.latitude = 28.6024; parking.longitude = -81.2001;
        Uri uri = ParkingMap.directionsUri(parking, null);
        assertNull(uri.getQueryParameter("origin"));
        assertNull(uri.getQueryParameter("dir_action"));
        assertEquals("28.6024,-81.2001", uri.getQueryParameter("destination"));
        assertEquals("walking", uri.getQueryParameter("travelmode"));
    }
}
