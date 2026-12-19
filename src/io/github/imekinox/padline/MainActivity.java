package io.github.imekinox.padline;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The whole screen is a trackpad. The phone registers as a Bluetooth HID mouse
 * and connects to a paired computer; nothing is installed on the computer.
 */
public class MainActivity extends Activity {
    static final String TAG = "Padline";

    static final int TOUCHPAD_REPORT_ID = Descriptor.TOUCHPAD_REPORT_ID;
    static final int TOUCHPAD_FEATURE_ID = Descriptor.TOUCHPAD_FEATURE_ID;
    static final int MAX_CONTACTS = Descriptor.MAX_CONTACTS;

    /** Everything the phone can be: the mouse and keys of mouse mode, the touchpad, and the status channel. */
    private byte[] descriptor() {
        DisplayMetrics metrics = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        boolean wide = metrics.widthPixels >= metrics.heightPixels;
        padWidth = Math.max(metrics.widthPixels, metrics.heightPixels);
        padHeight = Math.min(metrics.widthPixels, metrics.heightPixels);
        float alongDpi = wide ? metrics.xdpi : metrics.ydpi;
        float acrossDpi = wide ? metrics.ydpi : metrics.xdpi;
        return Descriptor.build(padWidth - 1, padHeight - 1,
            Math.round(padWidth / alongDpi * 254), Math.round(padHeight / acrossDpi * 254));
    }
    private int padWidth, padHeight;
    static final int REPORT_ID = 1;
    static final int MEDIA_REPORT_ID = 4;
    static final int MEDIA_PLAY_PAUSE = 1, MEDIA_NEXT = 2, MEDIA_PREVIOUS = 4, MEDIA_ACTION = 8;
    // Sent by the computer, not by the phone: one status field per report, a
    // field number followed by UTF-8 text or, for the spectrum, raw levels
    // (see host/padline-status).
    static final int STATUS_REPORT_ID = 3;

    static final int MOD_SHIFT = 0x02;
    static final int MOD_SUPER = 0x08;
    static final int KEY_TAB = 0x2B;
    static final int KEY_RIGHT = 0x4F;
    static final int KEY_LEFT = 0x50;

    // Cheap phones have a plain on/off motor with no click effect of its own, and
    // play touch feedback too weakly to feel. A short full-strength pulse sent as
    // media vibration is the closest those get to a trackpad click, and it is
    // crisp on better motors too.
    // Tunable without a rebuild:
    //   adb shell am start -n io.github.imekinox.padline/.MainActivity --ei click_ms 70
    //   adb shell am start -n io.github.imekinox.padline/.MainActivity --ei brightness 60
    static final int BRIGHTNESS = 45;
    // With no computer to talk to (asleep, off, out of range) the screen only
    // has to show that it is waiting.
    static final float IDLE_BRIGHTNESS = 0.10f;
    static final int CLICK_MS = 65;
    static final VibrationAttributes CLICK_ATTRIBUTES =
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA);

    static final int BUTTON_LEFT = 1;
    static final int BUTTON_RIGHT = 2;
    static final int BUTTON_MIDDLE = 4;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered;
    private boolean connected;
    private boolean started;
    private boolean pickerOpen;
    private Vibrator vibrator;
    private PadView pad;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("padline", MODE_PRIVATE);
        vibrator = getSystemService(Vibrator.class);
        adapter = getSystemService(BluetoothManager.class).getAdapter();

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Always wide, like a trackpad; the sensor only picks which way up.
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);

        pad = new PadView(this);
        setContentView(pad);
        tune(getIntent());
        hideSystemBars();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        tune(intent);
    }

    /** Take the click length from the launching intent, and play it so it can be judged. */
    private void tune(Intent intent) {
        int ms = intent.getIntExtra("click_ms", 0);
        if (ms > 0) {
            prefs.edit().putInt("click_ms", Math.min(ms, 300)).apply();
            click();
        }
        int brightness = intent.getIntExtra("brightness", 0);
        if (brightness > 0) {
            prefs.edit().putInt("brightness", Math.min(brightness, 100)).apply();
            if (connected) {
                setConnected(true);
            }
        }
    }

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            pad.setPhoneBattery(level < 0 ? -1 : level * 100 / Math.max(1, scale),
                intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.BLUETOOTH_CONNECT }, 1);
            return;
        }
        begin();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Android unregisters a HID app that leaves the foreground, which also
        // drops the connection; onStart registers again.
        started = false;
        unregisterReceiver(battery);
        main.removeCallbacksAndMessages(null);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            begin();
        } else {
            pad.setStatus(say("No Bluetooth permission: tap to grant it", "Sin permiso de Bluetooth: toca para concederlo"));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            hideSystemBars();
        }
    }

    @Override
    public void onBackPressed() {
        // An edge swipe on a trackpad shouldn't close it.
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // --- Bluetooth -----------------------------------------------------------

    private void begin() {
        if (adapter == null || !adapter.isEnabled()) {
            pad.setStatus(say("Turn Bluetooth on and tap the screen", "Enciende el Bluetooth y toca la pantalla"));
            return;
        }
        if (hid == null) {
            pad.setStatus(say("Starting…", "Iniciando…"));
            adapter.getProfileProxy(this, proxyListener, BluetoothProfile.HID_DEVICE);
        } else if (!registered) {
            register();
        } else {
            connect();
        }
    }

    private final BluetoothProfile.ServiceListener proxyListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            hid = (BluetoothHidDevice) proxy;
            if (started) {
                register();
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            hid = null;
            registered = false;
            setConnected(false);
        }
    };

    private void register() {
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "Padline", "Phone trackpad", "Padline", BluetoothHidDevice.SUBCLASS1_COMBO, descriptor());
        try {
            if (!hid.registerApp(sdp, null, null, getMainExecutor(), callback)) {
                pad.setStatus(say("This phone can't act as a Bluetooth mouse",
                    "El teléfono no permite actuar como mouse Bluetooth"));
            }
        } catch (SecurityException e) {
            pad.setStatus(say("No Bluetooth permission", "Sin permiso de Bluetooth"));
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice plugged, boolean nowRegistered) {
            Log.i(TAG, "registered=" + nowRegistered + " plugged=" + plugged);
            registered = nowRegistered;
            if (!nowRegistered) {
                setConnected(false);
                return;
            }
            connect();
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            Log.i(TAG, "connection " + device + " state=" + state);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                prefs.edit().putString("host", device.getAddress()).apply();
                setConnected(true);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED && device.equals(host)) {
                setConnected(false);
                // The computer may have been asleep or out of range; keep trying.
                main.postDelayed(MainActivity.this::connect, 4000);
            }
        }

        @Override
        public void onInterruptData(BluetoothDevice device, byte reportId, byte[] data) {
            if (reportId != STATUS_REPORT_ID || data.length < 1) {
                return;
            }
            if (data[0] == PadView.FIELD_MENU_ITEM && data.length >= 2) {
                // One entry of the pull-down list: its position, then its label.
                pad.setMenuItem(data[1], new String(data, 2, data.length - 2, StandardCharsets.UTF_8));
            } else if (data[0] == PadView.FIELD_MENU_COUNT && data.length >= 2) {
                pad.setMenuCount(data[1]);
            } else if (data[0] == PadView.FIELD_BARS) {
                // The audio spectrum: one level per byte rather than text.
                pad.setBars(Arrays.copyOfRange(data, 1, data.length));
            } else {
                pad.setField(data[0], new String(data, 1, data.length - 1, StandardCharsets.UTF_8));
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int size) {
            if (id == TOUCHPAD_FEATURE_ID) {
                // Five contacts at most, and pad type 0: a clickpad.
                hid.replyReport(device, type, id, new byte[] { MAX_CONTACTS });
            } else {
                hid.replyReport(device, type, id, new byte[5]);
            }
        }
    };

    /** Connect to the remembered computer, or ask which one when none is. */
    private void connect() {
        if (!started || !registered || connected || hid == null) {
            return;
        }
        if (host == null) {
            String saved = prefs.getString("host", null);
            if (saved != null) {
                host = adapter.getRemoteDevice(saved);
            }
        }
        if (host == null) {
            pick();
            return;
        }
        pad.setStatus(say("Connecting to ", "Conectando a ") + nameOf(host) + "…");
        try {
            hid.connect(host);
        } catch (SecurityException e) {
            pad.setStatus(say("No Bluetooth permission", "Sin permiso de Bluetooth"));
        }
    }

    private void pick() {
        if (pickerOpen) {
            return;
        }
        List<BluetoothDevice> bonded = new ArrayList<>(adapter.getBondedDevices());
        if (bonded.isEmpty()) {
            pad.setStatus(say("Pair the phone with the computer first, then tap here",
                "Empareja primero el teléfono con la computadora y toca aquí"));
            return;
        }
        String[] names = new String[bonded.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = nameOf(bonded.get(i));
        }
        pickerOpen = true;
        // The list has to be readable: the phone's own brightness while it is up.
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        pad.setStatus(say("Choose the computer", "Elige la computadora"));
        new AlertDialog.Builder(this)
            .setTitle(say("Connect to", "Conectar a"))
            .setItems(names, (dialog, which) -> {
                host = bonded.get(which);
                connect();
            })
            .setOnDismissListener(dialog -> {
                pickerOpen = false;
                if (!connected) {
                    setBrightness(IDLE_BRIGHTNESS);
                }
                hideSystemBars();
            })
            .show();
    }

    /** The English text, or the Spanish one on a phone set to Spanish. */
    static String say(String english, String spanish) {
        return "es".equals(Locale.getDefault().getLanguage()) ? spanish : english;
    }

    private String nameOf(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name != null ? name : device.getAddress();
        } catch (SecurityException e) {
            return device.getAddress();
        }
    }

    private void setBrightness(float level) {
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.screenBrightness = level;
        getWindow().setAttributes(attributes);
    }

    private void setConnected(boolean now) {
        connected = now;
        if (!now) pad.clearUsage();
        // A connected trackpad is mostly black; the brightness only has to make the
        // strip readable.
        setBrightness(now ? prefs.getInt("brightness", BRIGHTNESS) / 100f : IDLE_BRIGHTNESS);
        pad.setStatus(now ? nameOf(host) : say("Disconnected: tap to reconnect", "Desconectado: toca para reconectar"));
    }

    // --- Called by the pad ---------------------------------------------------

    boolean isConnected() {
        return connected;
    }

    /** A tap while disconnected: retry, or choose another computer after a long press. */
    void retry(boolean choose) {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.BLUETOOTH_CONNECT }, 1);
            return;
        }
        if (choose) {
            host = null;
            prefs.edit().remove("host").apply();
        }
        begin();
    }

    void send(int buttons, int dx, int dy, int wheel, int pan) {
        if (!connected || hid == null || host == null) {
            return;
        }
        try {
            hid.sendReport(host, REPORT_ID, new byte[] {
                (byte) buttons, (byte) clamp(dx), (byte) clamp(dy), (byte) clamp(wheel), (byte) clamp(pan)
            });
        } catch (SecurityException e) {
            setConnected(false);
        }
    }

    /**
     * Mouse mode's swipe shortcuts used a keyboard that no longer fits in the
     * descriptor beside the touchpad, so they do nothing now.
     */
    void key(int modifiers, int key) {
    }

    /**
     * Always, now: the descriptor has no room for the mouse the phone used to
     * be, so the gesture engine in PadView that drove it is not reached.
     */
    boolean touchpadMode() {
        return true;
    }

    /**
     * Report the contacts on the pad: for each, its id, whether it still touches,
     * and where, in view pixels. One that has just lifted is reported once more as
     * not touching.
     */
    void contacts(int count, int[] ids, boolean[] touching, float[] xs, float[] ys, boolean button) {
        if (!connected || hid == null || host == null) {
            return;
        }
        count = Math.min(count, MAX_CONTACTS);
        int per = Descriptor.CONTACTS_PER_REPORT;
        try {
            // Two contacts to a report; only the frame's first report carries the count.
            for (int first = 0; first == 0 || first < count; first += per) {
                byte[] report = new byte[per * 5 + 2];
                for (int i = first; i < Math.min(count, first + per); i++) {
                    int x = Math.max(0, Math.min(padWidth - 1, Math.round(xs[i])));
                    int y = Math.max(0, Math.min(padHeight - 1, Math.round(ys[i])));
                    int at = (i - first) * 5;
                    report[at] = (byte) (1 | (touching[i] ? 2 : 0) | (ids[i] & 0x0F) << 2);
                    report[at + 1] = (byte) x;
                    report[at + 2] = (byte) (x >> 8);
                    report[at + 3] = (byte) y;
                    report[at + 4] = (byte) (y >> 8);
                }
                report[per * 5] = (byte) (first == 0 ? count : 0);
                report[per * 5 + 1] = (byte) (button ? 1 : 0);
                hid.sendReport(host, TOUCHPAD_REPORT_ID, report);
            }
        } catch (SecurityException e) {
            setConnected(false);
        }
    }

    /** Press and release one of the MEDIA_ keys. */
    void media(int key) {
        if (!connected || hid == null || host == null) {
            return;
        }
        try {
            hid.sendReport(host, MEDIA_REPORT_ID, new byte[] { (byte) key });
            hid.sendReport(host, MEDIA_REPORT_ID, new byte[1]);
        } catch (SecurityException e) {
            setConnected(false);
        }
    }

    void click() {
        if (vibrator != null) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(prefs.getInt("click_ms", CLICK_MS), VibrationEffect.DEFAULT_AMPLITUDE),
                CLICK_ATTRIBUTES);
        }
    }

    private static int clamp(int value) {
        return Math.max(-127, Math.min(127, value));
    }
}
