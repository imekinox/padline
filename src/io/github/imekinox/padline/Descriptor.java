package io.github.imekinox.padline;

import java.io.ByteArrayOutputStream;

/**
 * The HID report descriptor: what the phone tells the computer it is. Plain
 * Java with no Android in it, so the bytes can also be produced and checked on
 * a computer.
 */
final class Descriptor {
    static final int TOUCHPAD_REPORT_ID = 5;
    static final int TOUCHPAD_FEATURE_ID = 6;
    static final int MAX_CONTACTS = 5;

    // Report 1 (mouse): three buttons, relative X, Y, wheel and horizontal pan, one byte each.
    // Report 2 (keyboard): modifiers, a reserved byte and six keys, for the swipe shortcuts.
    // Report 3 (vendor, output): the status the computer sends back.
    // Report 4 (consumer): play/pause, next and previous track, one bit each.
    // Reports 1 and 2 are only sent in mouse mode (see touchpadMode).
    private static final byte[] LEGACY_COLLECTIONS = {
        0x05, 0x01,                    // Usage Page (Generic Desktop)
        0x09, 0x02,                    // Usage (Mouse)
        (byte) 0xA1, 0x01,             // Collection (Application)
        (byte) 0x85, 0x01,             //   Report ID (1)
        0x09, 0x01,                    //   Usage (Pointer)
        (byte) 0xA1, 0x00,             //   Collection (Physical)
        0x05, 0x09,                    //     Usage Page (Buttons)
        0x19, 0x01, 0x29, 0x03,        //     Usage Min 1, Max 3
        0x15, 0x00, 0x25, 0x01,        //     Logical Min 0, Max 1
        (byte) 0x95, 0x03, 0x75, 0x01, //     3 x 1 bit
        (byte) 0x81, 0x02,             //     Input (Data, Var, Abs)
        (byte) 0x95, 0x01, 0x75, 0x05, //     1 x 5 bits of padding
        (byte) 0x81, 0x03,             //     Input (Const)
        0x05, 0x01,                    //     Usage Page (Generic Desktop)
        0x09, 0x30, 0x09, 0x31,        //     Usage X, Y
        0x09, 0x38,                    //     Usage Wheel
        0x15, (byte) 0x81, 0x25, 0x7F, //     Logical Min -127, Max 127
        0x75, 0x08, (byte) 0x95, 0x03, //     3 x 8 bits
        (byte) 0x81, 0x06,             //     Input (Data, Var, Rel)
        0x05, 0x0C,                    //     Usage Page (Consumer)
        0x0A, 0x38, 0x02,              //     Usage (AC Pan)
        0x15, (byte) 0x81, 0x25, 0x7F, //     Logical Min -127, Max 127
        0x75, 0x08, (byte) 0x95, 0x01, //     1 x 8 bits
        (byte) 0x81, 0x06,             //     Input (Data, Var, Rel)
        (byte) 0xC0,                   //   End Collection
        (byte) 0xC0,                   // End Collection

        0x05, 0x01,                    // Usage Page (Generic Desktop)
        0x09, 0x06,                    // Usage (Keyboard)
        (byte) 0xA1, 0x01,             // Collection (Application)
        (byte) 0x85, 0x02,             //   Report ID (2)
        0x05, 0x07,                    //   Usage Page (Keyboard)
        0x19, (byte) 0xE0, 0x29, (byte) 0xE7, // Usage Min Left Ctrl, Max Right GUI
        0x15, 0x00, 0x25, 0x01,        //   Logical Min 0, Max 1
        0x75, 0x01, (byte) 0x95, 0x08, //   8 x 1 bit of modifiers
        (byte) 0x81, 0x02,             //   Input (Data, Var, Abs)
        (byte) 0x95, 0x01, 0x75, 0x08, //   1 reserved byte
        (byte) 0x81, 0x01,             //   Input (Const)
        (byte) 0x95, 0x06, 0x75, 0x08, //   6 x 8 bits of keys
        0x15, 0x00, 0x25, 0x65,        //   Logical Min 0, Max 101
        0x19, 0x00, 0x29, 0x65,        //   Usage Min 0, Max 101
        (byte) 0x81, 0x00,             //   Input (Data, Array)
        (byte) 0xC0,                   // End Collection

        0x05, 0x0C,                    // Usage Page (Consumer)
        0x09, 0x01,                    // Usage (Consumer Control)
        (byte) 0xA1, 0x01,             // Collection (Application)
        (byte) 0x85, 0x04,             //   Report ID (4)
        0x15, 0x00, 0x25, 0x01,        //   Logical Min 0, Max 1
        0x75, 0x01, (byte) 0x95, 0x03, //   3 x 1 bit
        0x09, (byte) 0xCD,             //   Usage (Play/Pause)
        0x09, (byte) 0xB5,             //   Usage (Scan Next Track)
        0x09, (byte) 0xB6,             //   Usage (Scan Previous Track)
        (byte) 0x81, 0x02,             //   Input (Data, Var, Abs)
        (byte) 0x95, 0x05,             //   5 bits of padding
        (byte) 0x81, 0x01,             //   Input (Const)
        (byte) 0xC0,                   // End Collection
    };

    // The status channel goes last: the computer tells a Padline phone by the
    // descriptor ending in these bytes (host/signature.bin, written by
    // tools/signature.py), so regenerate that file after changing them.
    private static final byte[] STATUS_COLLECTION = {
        0x06, 0x00, (byte) 0xFF,       // Usage Page (Vendor 0xFF00)
        0x09, 0x01,                    // Usage (1)
        (byte) 0xA1, 0x01,             // Collection (Application)
        (byte) 0x85, 0x03,             //   Report ID (3)
        0x09, 0x01,                    //   Usage (1)
        0x15, 0x00, 0x26, (byte) 0xFF, 0x00, // Logical Min 0, Max 255
        0x75, 0x08, (byte) 0x95, 0x28, //   40 x 8 bits
        (byte) 0x91, 0x02,             //   Output (Data, Var, Abs)
        (byte) 0xC0                    // End Collection
    };

    // Report 5 is a multitouch touchpad of the kind laptops have: up to five
    // contacts, each with an id and a position, and one button under the whole
    // surface. The computer's own touchpad driver turns them into pointer
    // motion, scrolling, pinch, rotation and swipes. Report 6 (feature) tells it
    // how many contacts there can be and that the pad is a clickpad.

    /** The touchpad collection for a surface of the given size, in pixels and in tenths of a millimetre. */
    private static byte[] touchpadCollection(int width, int height, int widthMm10, int heightMm10) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        put(out, 0x05, 0x0D,             // Usage Page (Digitizer)
            0x09, 0x05,                  // Usage (Touch Pad)
            0xA1, 0x01,                  // Collection (Application)
            0x85, TOUCHPAD_REPORT_ID);
        for (int finger = 0; finger < MAX_CONTACTS; finger++) {
            put(out, 0x05, 0x0D,         //   Usage Page (Digitizer)
                0x09, 0x22,              //   Usage (Finger)
                0xA1, 0x02,              //   Collection (Logical)
                0x15, 0x00, 0x25, 0x01,  //     Logical Min 0, Max 1
                0x09, 0x47,              //     Usage (Confidence)
                0x09, 0x42,              //     Usage (Tip Switch)
                0x75, 0x01, 0x95, 0x02,  //     2 x 1 bit
                0x81, 0x02,              //     Input (Data, Var, Abs)
                0x09, 0x51,              //     Usage (Contact Identifier)
                0x25, 0x0F,              //     Logical Max 15
                0x75, 0x04, 0x95, 0x01,  //     1 x 4 bits
                0x81, 0x02,              //     Input (Data, Var, Abs)
                0x75, 0x02, 0x95, 0x01,  //     2 bits of padding
                0x81, 0x03,              //     Input (Const)
                0x05, 0x01,              //     Usage Page (Generic Desktop)
                0x09, 0x30,              //     Usage (X)
                0x26, width & 0xFF, width >> 8,           // Logical Max
                0x35, 0x00,              //     Physical Min 0
                0x46, widthMm10 & 0xFF, widthMm10 >> 8,   // Physical Max
                0x55, 0x0E, 0x65, 0x11,  //     Unit: centimetres x 10^-2
                0x75, 0x10, 0x95, 0x01,  //     1 x 16 bits
                0x81, 0x02,              //     Input (Data, Var, Abs)
                0x09, 0x31,              //     Usage (Y)
                0x26, height & 0xFF, height >> 8,
                0x46, heightMm10 & 0xFF, heightMm10 >> 8,
                0x81, 0x02,              //     Input (Data, Var, Abs)
                0xC0);                   //   End Collection
        }
        put(out, 0x05, 0x0D,             //   Usage Page (Digitizer)
            0x55, 0x0C, 0x66, 0x01, 0x10,        // Unit: seconds x 10^-4
            0x47, 0xFF, 0xFF, 0x00, 0x00,        // Physical Max 65535
            0x27, 0xFF, 0xFF, 0x00, 0x00,        // Logical Max 65535
            0x75, 0x10, 0x95, 0x01,
            0x09, 0x56,                  //   Usage (Scan Time)
            0x81, 0x02,
            0x55, 0x00, 0x65, 0x00, 0x45, 0x00,  // no unit from here on
            0x09, 0x54,                  //   Usage (Contact Count)
            0x25, 0x7F, 0x75, 0x08, 0x95, 0x01,
            0x81, 0x02,
            0x05, 0x09, 0x09, 0x01,      //   Usage (Button 1)
            0x25, 0x01, 0x75, 0x01, 0x95, 0x01,
            0x81, 0x02,
            0x75, 0x07, 0x95, 0x01,      //   7 bits of padding
            0x81, 0x03,
            0x05, 0x0D,                  //   Usage Page (Digitizer)
            0x85, TOUCHPAD_FEATURE_ID,
            0x09, 0x55,                  //   Usage (Contact Count Maximum)
            0x09, 0x59,                  //   Usage (Pad Type)
            0x25, 0x0F, 0x75, 0x04, 0x95, 0x02,
            0xB1, 0x02,                  //   Feature (Data, Var, Abs)
            0xC0);                       // End Collection
        return out.toByteArray();
    }

    private static void put(ByteArrayOutputStream out, int... bytes) {
        for (int value : bytes) {
            out.write(value);
        }
    }

    /**
     * Everything the phone can be: the mouse and keys of mouse mode, the
     * touchpad, and the status channel. Sizes are the last pixel on each axis
     * and the surface in tenths of a millimetre.
     */
    static byte[] build(int width, int height, int widthMm10, int heightMm10) {
        byte[] touchpad = touchpadCollection(width, height, widthMm10, heightMm10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(LEGACY_COLLECTIONS, 0, LEGACY_COLLECTIONS.length);
        out.write(touchpad, 0, touchpad.length);
        out.write(STATUS_COLLECTION, 0, STATUS_COLLECTION.length);
        return out.toByteArray();
    }

    public static void main(String[] sizes) throws Exception {
        System.out.write(build(Integer.parseInt(sizes[0]), Integer.parseInt(sizes[1]),
            Integer.parseInt(sizes[2]), Integer.parseInt(sizes[3])));
        System.out.flush();
    }
}
