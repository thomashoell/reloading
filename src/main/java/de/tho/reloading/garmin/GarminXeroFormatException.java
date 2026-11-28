package de.tho.reloading.garmin;

/** The file is not a shot list of a Garmin Xero chronograph. The message is meant for the user. */
public class GarminXeroFormatException extends Exception {

    public GarminXeroFormatException(String message) {
        super(message);
    }
}
