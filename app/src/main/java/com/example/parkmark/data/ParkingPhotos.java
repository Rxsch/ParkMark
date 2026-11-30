package com.example.parkmark.data;

// Apply the same limit inside serialized database transactions and in both photo forms.
public final class ParkingPhotos {
    public static final int MAX = 5;
    private ParkingPhotos() { }
    public static long insert(ParkDao dao, ParkingPhoto photo) {
        if (dao.photos(photo.locationId).size() >= MAX)
            throw new IllegalStateException("Maximum of 5 photos per parking spot.");
        return dao.insertPhoto(photo);
    }
}
