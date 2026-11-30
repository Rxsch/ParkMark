package com.example.parkmark.data;

import android.content.Context;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

// A single database enforces the USER, LOCATION, PHOTO, TIMER, and PERMIT relationships.
@Database(entities = {UserProfile.class, ParkingLocation.class, ParkingPhoto.class,
        ParkingTimer.class, ParkingPermit.class}, version = 2, exportSchema = true)
public abstract class ParkDatabase extends RoomDatabase {
    // Keep every existing parking record and its photos when adding the separate garage name.
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE parking_locations ADD COLUMN garageName TEXT NOT NULL DEFAULT ''");
        }
    };
    private static volatile ParkDatabase instance;
    public abstract ParkDao dao();

    public static ParkDatabase get(Context context) {
        if (instance == null) {
            synchronized (ParkDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(context.getApplicationContext(),
                            ParkDatabase.class, "parkmark.db").addMigrations(MIGRATION_1_2).build();
                }
            }
        }
        return instance;
    }
}
