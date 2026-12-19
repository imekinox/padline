package io.github.imekinox.padline;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Turns touches into mouse reports, the way a laptop trackpad does:
 * one finger moves, a tap clicks, two fingers scroll up and down, three fingers
 * tapped are a middle click, and tap-then-drag drags. Two fingers swiped
 * sideways move the focus to the window on that side (Super + Left/Right), and
 * three or four swiped sideways change workspace (Super + Tab), fingers left
 * for the next one as on a Mac. A right click is a two-finger tap,
 * a second finger tapped while the first rests, or a tap in the bottom right
 * corner.
 */
class PadView extends View {
    private static final long TAP_MS = 220;
    // How long a tap's press is held, waiting for a second touch to turn it into a drag.
    private static final long DRAG_WAIT_MS = 170;
    private static final float SLOP_DP = 6;
    private static final float SCROLL_STEP_DP = 16;
    // How far two fingers travel before the stroke is read as a scroll or a swipe,
    // and how far a swipe goes before it fires.
    private static final float DECIDE_DP = 14;
    private static final float SWIPE_DP = 55;
    private static final int UNDECIDED = 0, SCROLLING = 1, SWIPING = 2;
    // The bottom right corner that right-clicks, as a share of the pad.
    private static final float CORNER_WIDTH = 0.22f;
    private static final float CORNER_HEIGHT = 0.30f;

    private final MainActivity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface regular, bold;
    // Tokyo Night until the computer sends its own theme.
    private int accent = 0xFF7AA2F7, bright = 0xFFC0CAF5, dim = 0xFF565F89;
    private int red = 0xFFF7768E, green = 0xFF9ECE6A, yellow = 0xFFE0AF68;
    private int foreground = 0xFFA0A9D4, muted = 0xFF222637;
    private final RectF box = new RectF();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.ROOT);

    // The status strip the computer fills in, one field per report.
    static final int FIELD_WORKSPACE = 1, FIELD_BATTERY = 2, FIELD_TITLE = 3, FIELD_ARTIST = 4, FIELD_PLAYING = 5;
    static final int FIELD_THEME = 6, FIELD_TITLE_REST = 7, FIELD_BARS = 8, FIELD_VOLUME = 9;
    private static final int USAGE_FIRST = 12, USAGE_ROWS = 4;
    private final String[] usageLabels = new String[USAGE_ROWS];
    private final String[] usageValues = new String[USAGE_ROWS];
    private final int[] usagePercent = new int[USAGE_ROWS];
    private final String[] fields = { "", "", "", "", "", "", "", "", "", "" };
    private final SimpleDateFormat day = new SimpleDateFormat("d MMM", Locale.getDefault());
    // A tap on the strip waits this long for a second one before it plays or pauses.
    private static final long DOUBLE_TAP_MS = 280;
    private final Runnable playPause = this::playPause;
    private boolean tapPending;
    private final Runnable tick = this::invalidate;

    // The surface reacts to touch: a trail that fades behind each finger and
    // rings that spread from a click. Behind them, the spectrum of what is
    // playing on the computer.
    private static final long TRAIL_MS = 450, RIPPLE_MS = 560;
    private static final class Mark {
        float x, y;
        long at;
        int tag; // the pointer for a trail point, the button for a ripple
    }
    private final ArrayList<Mark> trail = new ArrayList<>();
    private final ArrayList<Mark> ripples = new ArrayList<>();
    private final Mark[] previous = new Mark[10];
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final float STRIP_DP = 58, MEDIA_SWIPE_DP = 48;
    // Touchpad mode: the computer interprets the contacts, and the phone only
    // watches for taps so it can answer them with a vibration and a ripple.
    private final int[] contactIds = new int[MainActivity.MAX_CONTACTS];
    private final boolean[] contactDown = new boolean[MainActivity.MAX_CONTACTS];
    private final float[] contactX = new float[MainActivity.MAX_CONTACTS];
    private final float[] contactY = new float[MainActivity.MAX_CONTACTS];
    private long padDownAt;
    private int padFingers;
    private float padDownX, padDownY, padTravel;
    // The pull-down list: up to fifteen entries the computer names, shown in two
    // columns over the pad. Picking one tells the computer its position.
    static final int FIELD_MENU_ITEM = 10, FIELD_MENU_COUNT = 11, MENU_MAX = 15;
    private final String[] menu = new String[MENU_MAX];
    private int menuCount;
    private boolean menuOpen;
    private float mediaY;
    private boolean mediaTouch;
    private float mediaX;
    private byte[] bars = new byte[0];
    private float[] shown = new float[0];
    private float[] peaks = new float[0];
    private LinearGradient spectrumUp, spectrumDown;
    private int spectrumFor;
    private float spectrumMiddle;
    private float fingerX, fingerY;
    private int phoneBattery = -1;
    private boolean phoneCharging;
    private final float density;
    private String status = "";

    private int buttons;
    private float lastX, lastY;
    private int lastCount;
    private float travel;
    private boolean moved;
    private int maxFingers;
    private long downAt;
    private float carryX, carryY;
    private float scrollY;
    private int twoFingers;
    private float strokeX, strokeY;
    private boolean swiped;
    private float downX, downY;
    private long secondAt;
    private float secondTravel;
    private boolean handled;
    private boolean tapHeld;
    private boolean dragging;

    private final Runnable releaseTap = () -> {
        tapHeld = false;
        setButton(MainActivity.BUTTON_LEFT, false);
    };

    PadView(MainActivity activity) {
        super(activity);
        this.activity = activity;
        density = getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        // The desktop's own font, which also carries the icons.
        regular = Typeface.createFromAsset(activity.getAssets(), "JetBrainsMonoNerdFont-Regular.ttf");
        bold = Typeface.createFromAsset(activity.getAssets(), "JetBrainsMonoNerdFont-Bold.ttf");
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        setKeepScreenOn(true);
    }

    private void touchpad(MotionEvent event, int action) {
        boolean lifting = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
        boolean cancelled = action == MotionEvent.ACTION_CANCEL;
        int count = Math.min(event.getPointerCount(), MainActivity.MAX_CONTACTS);
        for (int i = 0; i < count; i++) {
            contactIds[i] = event.getPointerId(i);
            contactDown[i] = !cancelled && !(lifting && i == event.getActionIndex());
            contactX[i] = event.getX(i);
            contactY[i] = event.getY(i);
        }

        if (action == MotionEvent.ACTION_DOWN) {
            padDownAt = event.getEventTime();
            padFingers = 1;
            padDownX = event.getX();
            padDownY = event.getY();
            padTravel = 0;
        }
        padFingers = Math.max(padFingers, event.getPointerCount());
        padTravel = Math.max(padTravel,
            (float) Math.hypot(event.getX() - padDownX, event.getY() - padDownY) / density);

        boolean tap = action == MotionEvent.ACTION_UP
            && event.getEventTime() - padDownAt < TAP_MS && padTravel < SLOP_DP;
        if (tap && padFingers == 1 && padDownX > getWidth() * (1 - CORNER_WIDTH)
                && padDownY > getHeight() * (1 - CORNER_HEIGHT)) {
            // A tap in the bottom right corner is a right click: press the pad's
            // button while the finger is still down there, which the computer
            // reads as a click in the right button area and not as a tap.
            contactDown[0] = true;
            activity.contacts(count, contactIds, contactDown, contactX, contactY, true);
            activity.contacts(count, contactIds, contactDown, contactX, contactY, false);
            contactDown[0] = false;
        }
        activity.contacts(count, contactIds, contactDown, contactX, contactY, false);

        if (tap && padFingers <= 3) {
            boolean corner = padFingers == 1 && padDownX > getWidth() * (1 - CORNER_WIDTH)
                && padDownY > getHeight() * (1 - CORNER_HEIGHT);
            mark(ripples, fingerX, fingerY, padFingers == 3 ? MainActivity.BUTTON_MIDDLE
                : padFingers == 2 || corner ? MainActivity.BUTTON_RIGHT : MainActivity.BUTTON_LEFT);
            activity.click();
            invalidate();
        }
    }

    void setMenuItem(int index, String label) {
        if (index >= 0 && index < MENU_MAX) {
            menu[index] = label;
            invalidate();
        }
    }

    void setMenuCount(int count) {
        menuCount = Math.max(0, Math.min(MENU_MAX, count));
        if (menuCount == 0) {
            menuOpen = false;
        }
        invalidate();
    }

    private RectF menuCell(int index) {
        float margin = 24 * density, gap = 10 * density;
        float top = (STRIP_DP + 14) * density;
        int rows = (menuCount + 1) / 2;
        float height = Math.min(56 * density, (getHeight() - top - 16 * density - gap * (rows - 1)) / rows);
        float width = (getWidth() - 2 * margin - gap) / 2;
        float left = margin + (index % 2) * (width + gap);
        float y = top + (index / 2) * (height + gap);
        return new RectF(left, y, left + width, y + height);
    }

    private void drawMenu(Canvas canvas) {
        fill.setColor(Color.BLACK);
        fill.setAlpha(225);
        canvas.drawRect(0, STRIP_DP * density + 2 * density, getWidth(), getHeight(), fill);
        String playing = fields[FIELD_TITLE] + fields[FIELD_TITLE_REST];
        for (int i = 0; i < menuCount; i++) {
            RectF cell = menuCell(i);
            String label = menu[i] == null ? "" : menu[i];
            boolean current = !label.isEmpty() && playing.startsWith(label);
            fill.setColor(current ? accent : muted);
            fill.setAlpha(255);
            canvas.drawRoundRect(cell, 10 * density, 10 * density, fill);
            paint(current ? bold : regular, current ? Color.BLACK : bright, 15);
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(TextUtils.ellipsize(label, text, cell.width() - 32 * density, TextUtils.TruncateAt.END).toString(),
                cell.left + 16 * density, cell.centerY() + 5 * density, text);
        }
    }

    private void playPause() {
        activity.media(MainActivity.MEDIA_PLAY_PAUSE);
    }

    void setBars(byte[] levels) {
        bars = levels;
        invalidate();
    }

    void setPhoneBattery(int level, boolean charging) {
        phoneBattery = level;
        phoneCharging = charging;
        invalidate();
    }

    private void mark(ArrayList<Mark> list, float x, float y, int tag) {
        Mark mark = new Mark();
        mark.x = x;
        mark.y = y;
        mark.at = SystemClock.uptimeMillis();
        mark.tag = tag;
        list.add(mark);
    }

    /** Draws the spectrum, the trails and the ripples; true while any of them is still moving. */
    private boolean drawSurface(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        boolean moving = false;

        // Spectrum: bars growing up from the middle of the pad, bass at the centre
        // and treble toward both edges, fading to nothing at their tips; a peak
        // mark rides each one, and a dimmer copy below is their reflection.
        if (shown.length != bars.length) {
            shown = new float[bars.length];
            peaks = new float[bars.length];
        }
        if (bars.length > 0) {
            float top = STRIP_DP * density;
            float middle = (top + getHeight()) / 2;
            float tallest = (getHeight() - top) * 0.44f;
            if (spectrumUp == null || spectrumFor != accent || spectrumMiddle != middle) {
                int clear = accent & 0x00FFFFFF;
                spectrumUp = new LinearGradient(0, middle, 0, middle - tallest,
                    new int[] { 0xE6000000 | clear, 0x8C000000 | (blend(accent, bright, 0.5f) & 0x00FFFFFF), clear },
                    new float[] { 0, 0.55f, 1 }, Shader.TileMode.CLAMP);
                spectrumDown = new LinearGradient(0, middle, 0, middle + tallest * 0.7f,
                    0x59000000 | clear, clear, Shader.TileMode.CLAMP);
                spectrumFor = accent;
                spectrumMiddle = middle;
            }
            int count = bars.length;
            float slot = getWidth() / (float) (count * 2);
            float half = slot * 0.21f;
            float gap = 1.5f * density;
            boolean any = false;
            for (int i = 0; i < count; i++) {
                shown[i] += ((bars[i] & 0xFF) - shown[i]) * 0.35f;
                peaks[i] = Math.max(shown[i], peaks[i] - 2.2f);
                any |= peaks[i] >= 0.5f;
            }
            if (any) {
                moving = true;
                for (int side = 0; side < 2; side++) {
                    for (int i = 0; i < count; i++) {
                        float x = getWidth() / 2f + (side == 0 ? -(i + 0.5f) : i + 0.5f) * slot;
                        float height = Math.max(density, shown[i] / 255f * tallest);
                        fill.setAlpha(255);
                        fill.setShader(spectrumUp);
                        box.set(x - half, middle - gap - height, x + half, middle - gap);
                        canvas.drawRoundRect(box, half, half, fill);
                        fill.setShader(spectrumDown);
                        box.set(x - half, middle + gap, x + half, middle + gap + height * 0.7f);
                        canvas.drawRoundRect(box, half, half, fill);
                        fill.setShader(null);
                        if (peaks[i] > shown[i] + 3) {
                            float peak = middle - gap - peaks[i] / 255f * tallest;
                            fill.setColor(bright);
                            fill.setAlpha(150);
                            canvas.drawRect(x - half, peak - 1.5f * density, x + half, peak, fill);
                        }
                    }
                }
                // The line they stand on.
                fill.setShader(null);
                fill.setColor(accent);
                fill.setAlpha(60);
                canvas.drawRect(0, middle - gap / 2, getWidth(), middle + gap / 2, fill);
            }
        }

        // Trails: each point joins the one before it from the same finger.
        while (!trail.isEmpty() && now - trail.get(0).at > TRAIL_MS) {
            trail.remove(0);
        }
        java.util.Arrays.fill(previous, null);
        stroke.setColor(accent);
        for (Mark point : trail) {
            if (point.tag < 0 || point.tag >= previous.length) {
                continue;
            }
            Mark before = previous[point.tag];
            if (before != null && point.at - before.at < 90) {
                float life = 1 - (now - point.at) / (float) TRAIL_MS;
                stroke.setAlpha((int) (210 * life));
                stroke.setStrokeWidth((2 + 10 * life) * density);
                canvas.drawLine(before.x, before.y, point.x, point.y, stroke);
            }
            previous[point.tag] = point;
        }
        // A soft glow under each finger still on the glass.
        fill.setColor(accent);
        for (Mark point : previous) {
            if (point != null && now - point.at < 120) {
                fill.setAlpha(46);
                canvas.drawCircle(point.x, point.y, 26 * density, fill);
            }
        }
        moving |= !trail.isEmpty();

        // Ripples: two rings, the second a beat behind the first.
        for (int i = ripples.size() - 1; i >= 0; i--) {
            if (now - ripples.get(i).at > RIPPLE_MS + 110) {
                ripples.remove(i);
            }
        }
        for (Mark ripple : ripples) {
            stroke.setColor(ripple.tag == MainActivity.BUTTON_RIGHT ? yellow
                : ripple.tag == MainActivity.BUTTON_MIDDLE ? green : accent);
            for (int ring = 0; ring < 2; ring++) {
                float progress = (now - ripple.at - ring * 110) / (float) RIPPLE_MS;
                if (progress < 0 || progress > 1) {
                    continue;
                }
                float eased = 1 - (1 - progress) * (1 - progress);
                stroke.setAlpha((int) (230 * (1 - progress)));
                stroke.setStrokeWidth((1 + 3 * (1 - progress)) * density);
                canvas.drawCircle(ripple.x, ripple.y, (10 + 120 * eased) * density, stroke);
            }
        }
        moving |= !ripples.isEmpty();

        // The phone's own battery, small, in the bottom left corner.
        if (phoneBattery >= 0) {
            paint(regular, !phoneCharging && phoneBattery <= 15 ? red : dim, 11);
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText((phoneCharging ? "\uF0E7 " : "\uF10B ") + phoneBattery + "%",
                24 * density, getHeight() - 14 * density, text);
        }
        return moving;
    }

    void setStatus(String status) {
        this.status = status;
        invalidate();
    }

    void setField(int field, String value) {
        if (field >= USAGE_FIRST && field < USAGE_FIRST + USAGE_ROWS) {
            int row = field - USAGE_FIRST;
            usageLabels[row] = null;
            int space = value.indexOf(' ');
            if (space > 0 && space < value.length() - 1) {
                try {
                    int percent = Integer.parseInt(value.substring(0, space));
                    if (percent >= 0 && percent <= 100) {
                        usagePercent[row] = percent;
                        usageValues[row] = percent + "%";
                        usageLabels[row] = value.substring(space + 1);
                    }
                } catch (NumberFormatException ignored) {
                    // An incomplete report leaves this slot empty.
                }
            }
            invalidate();
        } else if (field > 0 && field < fields.length && !value.equals(fields[field])) {
            fields[field] = value;
            if (field == FIELD_THEME) {
                applyTheme(value);
            }
            invalidate();
        }
    }

    void clearUsage() {
        java.util.Arrays.fill(usageLabels, null);
        invalidate();
    }

    // Keep the meters on the phone battery's baseline, leaving the pad unobstructed.
    private void drawUsage(Canvas canvas) {
        int count = 0;
        for (String label : usageLabels) {
            if (label != null) count++;
        }
        if (count == 0) return;

        float right = getWidth() - 24 * density;
        float baseline = getHeight() - 14 * density;
        float gap = 18 * density;
        // Leave room on the left for the phone icon and a three-digit charge.
        float slot = (right - 84 * density - gap * (count - 1)) / count;
        paint(regular, dim, 11);
        float valueWidth = text.measureText("100%");
        float longest = 0;
        for (String label : usageLabels) {
            if (label != null) longest = Math.max(longest, text.measureText(label));
        }
        float available = slot - valueWidth - 12 * density;
        float barWidth = Math.max(18 * density, Math.min(42 * density, available - longest));
        float labelWidth = available - barWidth;
        if (labelWidth <= 0) return;

        text.setTextAlign(Paint.Align.RIGHT);
        for (int i = USAGE_ROWS - 1; i >= 0; i--) {
            String label = usageLabels[i];
            if (label == null) continue;
            int percent = usagePercent[i];
            int color = percent >= 90 ? red : percent >= 75 ? yellow : accent;
            text.setColor(blend(dim, bright, 0.35f));
            canvas.drawText(usageValues[i], right, baseline, text);
            right -= valueWidth + 6 * density;

            float y = baseline - 4 * density;
            float half = Math.max(0.5f, 0.75f * density);
            fill.setColor(muted);
            canvas.drawRect(right - barWidth, y - half, right, y + half, fill);
            right -= barWidth;
            if (percent > 0) {
                fill.setColor(blend(dim, color, 0.75f));
                canvas.drawRect(right, y - half, right + Math.max(1f, barWidth * percent / 100f),
                    y + half, fill);
            }

            right -= 6 * density;
            text.setColor(dim);
            if (text.measureText(label) > labelWidth) {
                label = TextUtils.ellipsize(label, text, labelWidth, TextUtils.TruncateAt.END).toString();
            }
            canvas.drawText(label, right, baseline, text);
            right -= text.measureText(label) + gap;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float baseline = 36 * density;
        float margin = 24 * density;
        if (!activity.isConnected()) {
            paint(regular, foreground, 15);
            text.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(status, getWidth() / 2f, baseline, text);
            return;
        }
        if (drawSurface(canvas)) {
            postInvalidateOnAnimation();
        }

        drawUsage(canvas);

        // Left: the workspace number on the accent colour, as the bar marks the active one.
        float left = margin;
        if (!fields[FIELD_WORKSPACE].isEmpty()) {
            float side = 30 * density;
            box.set(left, baseline - side * 0.74f, left + side, baseline + side * 0.26f);
            fill.setColor(accent);
            canvas.drawRoundRect(box, 7 * density, 7 * density, fill);
            paint(bold, Color.BLACK, 17);
            text.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(fields[FIELD_WORKSPACE], box.centerX(), baseline, text);
            left = box.right + 20 * density;
        }

        // Right: the time, and before it the computer's battery.
        float right = getWidth() - margin;
        paint(bold, bright, 17);
        text.setTextAlign(Paint.Align.RIGHT);
        String time = clock.format(new Date());
        canvas.drawText(time, right, baseline, text);
        right -= text.measureText(time) + 12 * density;
        paint(regular, dim, 15);
        String date = day.format(new Date()).replace(".", "");
        canvas.drawText(date, right, baseline, text);
        right -= text.measureText(date) + 22 * density;

        int level = batteryLevel();
        if (level >= 0) {
            boolean charging = fields[FIELD_BATTERY].contains("+");
            paint(regular, foreground, 15);
            String percent = level + "%";
            canvas.drawText(percent, right, baseline, text);
            right -= text.measureText(percent) + 12 * density;
            // Nerd Font battery glyphs, empty to full, and the bolt while charging.
            String glyph = charging ? "\uF0E7" : String.valueOf((char) (0xF244 - Math.min(4, (level + 12) / 25)));
            paint(regular, charging ? accent : level <= 15 ? red : level <= 30 ? yellow : green, 16);
            canvas.drawText(glyph, right, baseline, text);
            right -= text.measureText(glyph) + 22 * density;
        }

        // Before the battery, the computer's volume.
        String volume = fields[FIELD_VOLUME].replaceAll("[^0-9]", "");
        if (!volume.isEmpty()) {
            boolean muted = fields[FIELD_VOLUME].contains("m");
            paint(regular, muted ? dim : foreground, 15);
            String percent = volume + "%";
            canvas.drawText(percent, right, baseline, text);
            right -= text.measureText(percent) + 10 * density;
            String glyph = muted ? "\uF026" : Integer.parseInt(volume) < 34 ? "\uF027" : "\uF028";
            paint(regular, muted ? dim : accent, 16);
            canvas.drawText(glyph, right, baseline, text);
            right -= text.measureText(glyph) + 22 * density;
        }

        // Between them: what is playing, or the computer's name until it says.
        text.setTextAlign(Paint.Align.LEFT);
        float room = right - left;
        if (fields[FIELD_TITLE].isEmpty()) {
            paint(regular, dim, 15);
            canvas.drawText(TextUtils.ellipsize(status, text, room, TextUtils.TruncateAt.END).toString(), left, baseline, text);
        } else {
            boolean playing = "1".equals(fields[FIELD_PLAYING]);
            paint(regular, playing ? green : dim, 14);
            String icon = playing ? "\uF04B" : "\uF04C";
            canvas.drawText(icon, left, baseline, text);
            float x = left + text.measureText(icon) + 12 * density;

            paint(regular, bright, 15);
            String title = TextUtils.ellipsize(fields[FIELD_TITLE] + fields[FIELD_TITLE_REST], text, right - x,
                TextUtils.TruncateAt.END).toString();
            canvas.drawText(title, x, baseline, text);
            x += text.measureText(title) + 12 * density;

            if (!fields[FIELD_ARTIST].isEmpty() && right - x > 60 * density) {
                paint(regular, dim, 15);
                canvas.drawText(TextUtils.ellipsize(fields[FIELD_ARTIST], text, right - x, TextUtils.TruncateAt.END).toString(),
                    x, baseline, text);
            }
        }

        // A hairline closes the strip; everything below it is trackpad.
        fill.setColor(muted);
        canvas.drawRect(margin, STRIP_DP * density, getWidth() - margin, STRIP_DP * density + Math.max(1, density), fill);

        if (menuOpen) {
            drawMenu(canvas);
        }

        // Keep the clock moving.
        removeCallbacks(tick);
        postDelayed(tick, 20000);
    }

    private void paint(Typeface face, int color, float sizeDp) {
        text.setTypeface(face);
        text.setColor(color);
        text.setTextSize(sizeDp * density);
    }

    private int batteryLevel() {
        String digits = fields[FIELD_BATTERY].replaceAll("[^0-9]", "");
        return digits.isEmpty() ? -1 : Math.min(100, Integer.parseInt(digits));
    }

    /** Six colours from the desktop theme, as hex run together: accent, bright, dim, red, green, yellow. */
    private void applyTheme(String hex) {
        if (hex.length() < 36) {
            return;
        }
        try {
            accent = 0xFF000000 | Integer.parseInt(hex.substring(0, 6), 16);
            bright = 0xFF000000 | Integer.parseInt(hex.substring(6, 12), 16);
            dim = 0xFF000000 | Integer.parseInt(hex.substring(12, 18), 16);
            red = 0xFF000000 | Integer.parseInt(hex.substring(18, 24), 16);
            green = 0xFF000000 | Integer.parseInt(hex.substring(24, 30), 16);
            yellow = 0xFF000000 | Integer.parseInt(hex.substring(30, 36), 16);
            foreground = blend(bright, dim, 0.3f);
            muted = blend(dim, Color.BLACK, 0.6f);
        } catch (NumberFormatException ignored) {
            // Keep the colours it had.
        }
    }

    private static int blend(int a, int b, float towardB) {
        float keep = 1 - towardB;
        return Color.rgb(
            (int) (Color.red(a) * keep + Color.red(b) * towardB),
            (int) (Color.green(a) * keep + Color.green(b) * towardB),
            (int) (Color.blue(a) * keep + Color.blue(b) * towardB));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!activity.isConnected()) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                activity.retry(event.getEventTime() - event.getDownTime() > 600);
            }
            return true;
        }

        int action = event.getActionMasked();

        if (menuOpen) {
            // The list has the whole pad: a tap picks an entry, a tap anywhere else closes it.
            if (action == MotionEvent.ACTION_UP) {
                for (int i = 0; i < menuCount; i++) {
                    if (menuCell(i).contains(event.getX(), event.getY())) {
                        activity.media((i + 1) << 4);
                        mark(ripples, event.getX(), event.getY(), MainActivity.BUTTON_MIDDLE);
                        activity.click();
                        break;
                    }
                }
                menuOpen = false;
                invalidate();
            }
            return true;
        }

        // A touch that starts on the strip while something is playing controls
        // the music instead of the pointer: tap to play or pause, swipe right
        // for the next track, left for the previous one.
        if (action == MotionEvent.ACTION_DOWN) {
            mediaTouch = event.getY() < STRIP_DP * density && !fields[FIELD_TITLE].isEmpty();
            mediaX = event.getX();
            mediaY = event.getY();
        }
        if (mediaTouch) {
            if (action == MotionEvent.ACTION_UP) {
                float across = event.getX() - mediaX;
                boolean swipe = Math.abs(across) > MEDIA_SWIPE_DP * density;
                if (menuCount > 0 && event.getY() - mediaY > MEDIA_SWIPE_DP * density
                        && event.getY() - mediaY > Math.abs(across)) {
                    // Pulled down from the strip: the computer's list drops open.
                    menuOpen = true;
                    activity.click();
                    invalidate();
                } else if (swipe || event.getEventTime() - event.getDownTime() < 400) {
                    if (swipe) {
                        activity.media(across > 0 ? MainActivity.MEDIA_NEXT : MainActivity.MEDIA_PREVIOUS);
                    } else if (tapPending) {
                        // The second tap of two: your own action instead of play or pause.
                        removeCallbacks(playPause);
                        tapPending = false;
                        activity.media(MainActivity.MEDIA_ACTION);
                    } else {
                        tapPending = true;
                        postDelayed(playPause, DOUBLE_TAP_MS);
                        postDelayed(() -> tapPending = false, DOUBLE_TAP_MS);
                    }
                    mark(ripples, event.getX(), event.getY(), MainActivity.BUTTON_MIDDLE);
                    activity.click();
                    invalidate();
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < event.getPointerCount(); i++) {
                mark(trail, event.getX(i), event.getY(i), event.getPointerId(i));
            }
            invalidate();
        }
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            // Where a click lands: the finger that just moved, landed or lifted.
            int index = action == MotionEvent.ACTION_MOVE ? 0 : event.getActionIndex();
            fingerX = event.getX(index);
            fingerY = event.getY(index);
        }

        if (activity.touchpadMode()) {
            touchpad(event, action);
            return true;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downAt = SystemClock.uptimeMillis();
                maxFingers = 1;
                downX = event.getX();
                downY = event.getY();
                handled = false;
                moved = false;
                travel = 0;
                scrollY = 0;
                resetStroke();
                lastCount = 0;
                if (tapHeld) {
                    // A touch right after a tap: keep the button down and drag with it.
                    main.removeCallbacks(releaseTap);
                    tapHeld = false;
                    dragging = true;
                }
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                maxFingers = Math.max(maxFingers, event.getPointerCount());
                lastCount = 0;
                resetStroke();
                if (event.getPointerCount() == 2) {
                    secondAt = SystemClock.uptimeMillis();
                    secondTravel = 0;
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
                lastCount = 0;
                // One finger resting and another tapped beside it, however long
                // the first has been down: the Mac's two-finger secondary click.
                if (event.getPointerCount() == 2 && maxFingers == 2 && !dragging
                        && SystemClock.uptimeMillis() - secondAt < TAP_MS && secondTravel < SLOP_DP) {
                    press(MainActivity.BUTTON_RIGHT);
                    handled = true;
                }
                break;

            case MotionEvent.ACTION_MOVE:
                move(event);
                break;

            case MotionEvent.ACTION_UP:
                lift(SystemClock.uptimeMillis() - downAt < TAP_MS && !moved);
                break;

            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(releaseTap);
                tapHeld = dragging = false;
                setButton(MainActivity.BUTTON_LEFT, false);
                break;

            default:
                break;
        }
        return true;
    }

    private void move(MotionEvent event) {
        int count = event.getPointerCount();
        float x = 0, y = 0;
        for (int i = 0; i < count; i++) {
            x += event.getX(i);
            y += event.getY(i);
        }
        x /= count;
        y /= count;

        // The centre jumps when a finger lands or lifts; start over from it.
        if (count != lastCount) {
            lastCount = count;
            lastX = x;
            lastY = y;
            return;
        }
        float dx = (x - lastX) / density;
        float dy = (y - lastY) / density;
        lastX = x;
        lastY = y;
        if (count == 2) {
            secondTravel += Math.hypot(dx, dy);
        }

        if (!moved) {
            travel += Math.hypot(dx, dy);
            if (travel < SLOP_DP) {
                return;
            }
            moved = true;
        }

        if (count == 1) {
            point(dx, dy);
        } else if (count == 2) {
            twoFingers(dx, dy);
        } else {
            strokeX += dx;
            if (!swiped && Math.abs(strokeX) > SWIPE_DP) {
                swiped = true;
                activity.click();
                // Fingers left bring the next workspace in, as on a Mac.
                activity.key(MainActivity.MOD_SUPER | (strokeX > 0 ? MainActivity.MOD_SHIFT : 0), MainActivity.KEY_TAB);
            }
        }
    }

    private void resetStroke() {
        twoFingers = UNDECIDED;
        strokeX = strokeY = 0;
        swiped = false;
    }

    /** A two-finger stroke is a scroll or a sideways swipe, decided once by where it starts going. */
    private void twoFingers(float dx, float dy) {
        if (twoFingers == UNDECIDED) {
            strokeX += dx;
            strokeY += dy;
            if (Math.hypot(strokeX, strokeY) < DECIDE_DP) {
                return;
            }
            twoFingers = Math.abs(strokeX) > 1.5f * Math.abs(strokeY) ? SWIPING : SCROLLING;
            if (twoFingers == SCROLLING) {
                scroll(strokeY);
            }
            return;
        }
        if (twoFingers == SCROLLING) {
            scroll(dy);
            return;
        }
        strokeX += dx;
        if (!swiped && Math.abs(strokeX) > SWIPE_DP) {
            swiped = true;
            activity.click();
            activity.key(MainActivity.MOD_SUPER, strokeX > 0 ? MainActivity.KEY_RIGHT : MainActivity.KEY_LEFT);
        }
    }

    /** Faster strokes travel further, so a flick crosses the screen and a slow drag is precise. */
    private void point(float dx, float dy) {
        float speed = (float) Math.hypot(dx, dy);
        float gain = 1.3f + Math.min(speed * 0.14f, 2.6f);
        carryX += dx * gain;
        carryY += dy * gain;
        int stepX = (int) carryX;
        int stepY = (int) carryY;
        if (stepX == 0 && stepY == 0) {
            return;
        }
        carryX -= stepX;
        carryY -= stepY;
        activity.send(buttons, stepX, stepY, 0, 0);
    }

    /** Content follows the fingers, as on a Mac. */
    private void scroll(float dy) {
        scrollY += dy;
        int wheel = (int) (scrollY / SCROLL_STEP_DP);
        if (wheel == 0) {
            return;
        }
        scrollY -= wheel * SCROLL_STEP_DP;
        activity.send(buttons, 0, 0, wheel, 0);
    }

    private void lift(boolean tap) {
        if (dragging) {
            dragging = false;
            setButton(MainActivity.BUTTON_LEFT, false);
            if (tap) {
                // Two quick taps: the first click is done, this is the second.
                press(MainActivity.BUTTON_LEFT);
            }
            return;
        }
        if (!tap || handled) {
            return;
        }
        switch (maxFingers) {
            case 1:
                if (downX > getWidth() * (1 - CORNER_WIDTH) && downY > getHeight() * (1 - CORNER_HEIGHT)) {
                    press(MainActivity.BUTTON_RIGHT);
                    break;
                }
                mark(ripples, fingerX, fingerY, MainActivity.BUTTON_LEFT);
                activity.click();
                setButton(MainActivity.BUTTON_LEFT, true);
                tapHeld = true;
                main.postDelayed(releaseTap, DRAG_WAIT_MS);
                break;
            case 2:
                press(MainActivity.BUTTON_RIGHT);
                break;
            case 3:
                press(MainActivity.BUTTON_MIDDLE);
                break;
            default:
                break;
        }
    }

    private void press(int button) {
        mark(ripples, fingerX, fingerY, button);
        activity.click();
        setButton(button, true);
        setButton(button, false);
    }

    private void setButton(int button, boolean down) {
        buttons = down ? buttons | button : buttons & ~button;
        activity.send(buttons, 0, 0, 0, 0);
    }
}
