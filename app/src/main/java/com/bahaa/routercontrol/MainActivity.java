package com.bahaa.routercontrol;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.DhcpInfo;
import android.net.http.SslError;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.SslErrorHandler;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.JavascriptInterface;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import java.util.concurrent.TimeUnit;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Router Manager — Arabic RTL, Material 3 style UI (programmatic views).
 * Screens: الرئيسية / الأجهزة / اختبار السرعة / الإعدادات / حسابي + bottom navigation.
 * Real functionality: gateway detection, LAN ping-sweep scan + ARP table,
 * Cloudflare speed test, Wi-Fi signal (RSSI), router admin WebView
 * (https://192.168.1.1, self-signed SSL accepted only for 192.168.1.1).
 * Actions the app cannot truly perform yet (حظر جهاز، تغيير اسم الشبكة،
 * تغيير الباسورد، إعادة التشغيل) open the router admin page with guided
 * Innbox G83 steps instead of faking success.
 */
public class MainActivity extends AppCompatActivity {

    // Palette from the design Bahaa sent
    private static final int NAVY = 0xFF0E2233;
    private static final int NAVY_CARD = 0xFF16334A;
    private static final int TEAL = 0xFF2E8B74;
    private static final int TEAL_LIGHT = 0xFF14382F;
    private static final int BG = 0xFF0E2233;
    private static final int CARD_BG = 0xFF16334A;
    private static final int TEXT_DARK = 0xFFFFFFFF;
    private static final int TEXT_MUTED = 0xFFB9CBD6;
    private static final int TEXT_ON_DARK = 0xFFFFFFFF;
    private static final int TEXT_ON_DARK_MUTED = 0xFFB9CBD6;
    private static final int RED = 0xFFD9534F;

    private final ExecutorService pool = Executors.newFixedThreadPool(32);

    // Screens
    private LinearLayout homeScreen, devicesScreen, speedScreen, settingsScreen, accountScreen;
    private final List<TextView> navItems = new ArrayList<>();

    // Home widgets
    private TextView homeWifiName, homeDeviceCount, homeRouterIp, homeSpeedSummary, homeSignal;
    // Devices widgets
    private TextView devicesSubtitle, newDeviceBanner;
    private LinearLayout devicesList;
    private LinearLayout macListBox;
    private final Set<String> newDeviceIps = new HashSet<>();
    private TextView connectedNowTitle;
    private ProgressBar scanProgress;
    private LinearLayout blockedBox;
    private Button scanButton;
    private boolean importMode = false;
    private String directAction = null;
    private String directValue = null;
    private android.app.ProgressDialog directProgress;
    // Speed widgets
    private TextView bigDownload, downloadValue, pingValue, uploadValue, speedStatus;
    private Button startSpeedButton;
    private boolean speedRunning = false;
    // Settings widgets
    private EditText gatewayInput;
    // Router admin overlay
    private LinearLayout routerOverlay;
    private TextView routerSteps;
    private WebView webView;

    private String gatewayIp = "192.168.1.1";
    private String[] pendingClicks = new String[0];
    private TextView speedHistory;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        gatewayIp = detectGateway();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);

        FrameLayout screens = new FrameLayout(this);
        homeScreen = buildHomeScreen();
        devicesScreen = buildDevicesScreen();
        speedScreen = buildSpeedScreen();
        settingsScreen = buildSettingsScreen();
        accountScreen = buildAccountScreen();
        screens.addView(homeScreen);
        screens.addView(devicesScreen);
        screens.addView(speedScreen);
        screens.addView(settingsScreen);
        screens.addView(accountScreen);
        root.addView(screens, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(buildBottomNav());

        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        frame.addView(root);
        routerOverlay = buildRouterOverlay();
        routerOverlay.setVisibility(View.GONE);
        frame.addView(routerOverlay);

        setContentView(frame);
        showScreen(homeScreen, 0);
        refreshHomeStatus();
        checkForUpdate(false);
        WorkManager.getInstance(this).cancelUniqueWork("monitor");
        setPref("monitor_enabled", false);
    }

    // ---------- small view helpers ----------

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable outlined(int strokeColor, int fillColor, int radiusDp) {
        GradientDrawable d = rounded(fillColor, radiusDp);
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return t;
    }

    private LinearLayout card(int bgColor) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(bgColor, 20));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        c.setLayoutParams(lp);
        return c;
    }

    private Button tealButton(String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(TEAL, 16));
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setMinHeight(dp(52));
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private Button outlinedButton(String label, View.OnClickListener listener) {
        Button b = tealButton(label, listener);
        b.setTextColor(TEXT_DARK);
        b.setBackground(outlined(0xFF2A4A63, CARD_BG, 16));
        return b;
    }

    private LinearLayout screenScroll(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(12), 0, dp(20));
        int screenDp = (int) (getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int contentWidth = screenDp > 680 ? dp(640) : -1;
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(contentWidth, -2);
        clp.gravity = Gravity.CENTER_HORIZONTAL;
        content.setLayoutParams(clp);
        FrameLayout holder = new FrameLayout(this);
        holder.addView(content);
        scroll.addView(holder);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        return wrap;
    }

    private void addTitle(LinearLayout content, String title, String subtitle, int titleColor, int subtitleColor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(text(title, 24, titleColor, true));
        if (subtitle != null) box.addView(text(subtitle, 14, subtitleColor, false));
        content.addView(box);
    }

    // ---------- bottom navigation ----------

    private LinearLayout buildBottomNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(CARD_BG);
        nav.setPadding(dp(8), dp(6), dp(8), dp(6));
        String[] labels = {"⌂\nالرئيسية", "▦\nالأجهزة", "⚙\nالإعدادات", "◉\nحسابي"};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView item = text(labels[i], 13, TEXT_MUTED, true);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(8), dp(4), dp(8));
            item.setOnClickListener(v -> {
                if (index == 0) { showScreen(homeScreen, 0); refreshHomeStatus(); }
                else if (index == 1) showScreen(devicesScreen, 1);
                else if (index == 2) showScreen(settingsScreen, 2);
                else showScreen(accountScreen, 3);
            });
            navItems.add(item);
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return nav;
    }

    private void showScreen(LinearLayout screen, int navIndex) {
        homeScreen.setVisibility(screen == homeScreen ? View.VISIBLE : View.GONE);
        devicesScreen.setVisibility(screen == devicesScreen ? View.VISIBLE : View.GONE);
        speedScreen.setVisibility(screen == speedScreen ? View.VISIBLE : View.GONE);
        settingsScreen.setVisibility(screen == settingsScreen ? View.VISIBLE : View.GONE);
        accountScreen.setVisibility(screen == accountScreen ? View.VISIBLE : View.GONE);
        for (int i = 0; i < navItems.size(); i++) {
            navItems.get(i).setTextColor(i == navIndex ? TEAL : TEXT_MUTED);
            navItems.get(i).setBackground(i == navIndex ? rounded(TEAL_LIGHT, 14) : null);
        }
    }

    // ---------- الرئيسية ----------

    private LinearLayout buildHomeScreen() {
        LinearLayout content = new LinearLayout(this);
        addTitle(content, "الراوتر", "إدارة الشبكة المنزلية", TEXT_DARK, TEXT_MUTED);

        // Connected status card (navy)
        LinearLayout status = card(NAVY);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        TextView connected = text("● متصل", 20, TEXT_ON_DARK, true);
        TextView connectedEn = text("Connected", 13, TEXT_ON_DARK_MUTED, false);
        LinearLayout statusTexts = new LinearLayout(this);
        statusTexts.setOrientation(LinearLayout.VERTICAL);
        statusTexts.addView(connected);
        statusTexts.addView(connectedEn);
        statusRow.addView(statusTexts, new LinearLayout.LayoutParams(0, -2, 1));
        statusRow.addView(text("📶", 30, TEXT_ON_DARK, false));
        status.addView(statusRow);

        homeWifiName = text("شبكة الواي فاي الحالية", 17, TEXT_ON_DARK, true);
        homeWifiName.setPadding(0, dp(12), 0, 0);
        status.addView(homeWifiName);
        homeDeviceCount = text("الأجهزة المتصلة: — (اعمل فحص من شاشة الأجهزة)", 14, TEXT_ON_DARK_MUTED, false);
        status.addView(homeDeviceCount);
        homeSignal = text("قوة الإشارة: —", 14, TEXT_ON_DARK_MUTED, false);
        status.addView(homeSignal);
        content.addView(status);

        // IP + speed summary card
        LinearLayout info = card(CARD_BG);
        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        LinearLayout ipBox = new LinearLayout(this);
        ipBox.setOrientation(LinearLayout.VERTICAL);
        ipBox.addView(text("عنوان IP الراوتر", 13, TEXT_MUTED, false));
        homeRouterIp = text(gatewayIp, 19, TEXT_DARK, true);
        ipBox.addView(homeRouterIp);
        LinearLayout speedBox = new LinearLayout(this);
        speedBox.setOrientation(LinearLayout.VERTICAL);
        speedBox.addView(text("سرعة الاتصال", 13, TEXT_MUTED, false));
        homeSpeedSummary = text("— Mbps", 19, TEAL, true);
        speedBox.addView(homeSpeedSummary);
        infoRow.addView(ipBox, new LinearLayout.LayoutParams(0, -2, 1));
        infoRow.addView(speedBox, new LinearLayout.LayoutParams(0, -2, 1));
        info.addView(infoRow);
        content.addView(info);

        // 4 action tiles
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        tiles.setPadding(dp(12), dp(4), dp(12), dp(4));
        tiles.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        LinearLayout tilesRow1 = tiles;
        LinearLayout tilesRow2 = tiles;
        tilesRow1.addView(tile("▦", "الأجهزة", v -> { showScreen(devicesScreen, 1); scanDevices(); }));
        tilesRow1.addView(tile("◔", "اختبار السرعة", v -> showScreen(speedScreen, 0)));
        tilesRow2.addView(tile("≋", "قوة الإشارة", v -> showSignalStrength()));
        tilesRow2.addView(tile("↻", "إعادة التشغيل", v -> confirmThen(
                "إعادة تشغيل الراوتر؟",
                "النت هيفصل عن كل الأجهزة حوالي دقيقتين لحد ما الراوتر يرجع يشتغل.",
                () -> directRouterAction("reboot", "",
                    "بنعمل إعادة تشغيل للراوتر، استنى دقيقتين لحد ما الشبكة ترجع.",
                    "SYSTEM", "Reboot/Restore"))));
        content.addView(tiles);

        content.addView(tealButton("تغيير اسم الشبكة ✎", v -> {
            EditText input = new EditText(this);
            input.setHint("اسم الشبكة الجديد");
            new AlertDialog.Builder(this).setTitle("تغيير اسم الشبكة").setView(input)
                .setPositiveButton("تغيير", (d, w) -> {
                    String v2 = input.getText().toString().trim();
                    if (!v2.isEmpty()) directRouterAction("ssid", v2,
                        "بنغير اسم الشبكة لــ " + v2 + ". بعدها موبايلك هيفصل ولازم تتصل بالاسم الجديد.",
                        "WI-FI", "2.4 GHz");
                }).setNegativeButton("إلغاء", null).show();
        }));
        content.addView(outlinedButton("تغيير الباسورد 🔒", v -> {
            EditText input = new EditText(this);
            input.setHint("باسورد الواي فاي الجديد (8 حروف على الأقل)");
            new AlertDialog.Builder(this).setTitle("تغيير باسورد الواي فاي")
                .setMessage("أول ما يتغير، كل الأجهزة هتفصل ولازم توصلها بالباسورد الجديد.")
                .setView(input)
                .setPositiveButton("تغيير", (d, w) -> {
                    String v2 = input.getText().toString().trim();
                    if (v2.length() >= 8) directRouterAction("wifipass", v2,
                        "بنغير باسورد الواي فاي. بعدها اتصل بالباسورد الجديد.",
                        "WI-FI", "2.4 GHz");
                    else Toast.makeText(this, "الباسورد لازم 8 حروف على الأقل", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("إلغاء", null).show();
        }));
        LinearLayout hideRow = new LinearLayout(this);
        hideRow.setOrientation(LinearLayout.HORIZONTAL);
        hideRow.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        Button hideBtn = outlinedButton("إخفاء الشبكة 🙈", v -> confirmThen(
                "إخفاء الشبكة؟",
                "اسم الشبكة مش هيظهر في البحث، وهتوصل أجهزتك بإدخال الاسم والباسورد يدوياً.",
                () -> directRouterAction("hide", "", "بنخفي الشبكة.", "WI-FI", "2.4 GHz")));
        hideBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        hideRow.addView(hideBtn);
        Button unhideBtn = outlinedButton("إظهار الشبكة 👀", v ->
                directRouterAction("unhide", "", "بنظهر الشبكة تاني.", "WI-FI", "2.4 GHz"));
        unhideBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        hideRow.addView(unhideBtn);
        content.addView(hideRow);
        LinearLayout securityCard = card(TEAL_LIGHT);
        securityCard.addView(text("🛡 فحص أمان سريع", 16, TEXT_DARK, true));
        securityCard.addView(text("• خلي وضع الأمان WPA2 (AES) مش WPA/TKIP القديم\n• باسورد واي فاي طويل ومختلف عن باسورد الأدمن\n• اقفل WPS لو مش بتستخدمه\n• راجع قائمة الأجهزة المتصلة من وقت للتاني",
                14, TEXT_DARK, false));
        content.addView(securityCard);
        content.addView(text("لازم تكون متصل بواي فاي البيت عشان فحص الأجهزة وفتح صفحة الراوتر يشتغلوا.",
                13, TEXT_MUTED, false));
        ((TextView) content.getChildAt(content.getChildCount() - 1)).setPadding(dp(20), dp(8), dp(20), 0);

        return screenScroll(content);
    }

    private LinearLayout tile(String icon, String label, View.OnClickListener listener) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(CARD_BG, 18));
        t.setPadding(dp(4), dp(14), dp(4), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        t.setLayoutParams(lp);
        TextView iconView = text(icon, 24, TEAL, true);
        iconView.setGravity(Gravity.CENTER);
        TextView labelView = text(label, 12, TEXT_DARK, true);
        labelView.setSingleLine(true);
        labelView.setGravity(Gravity.CENTER);
        t.addView(iconView);
        t.addView(labelView);
        t.setOnClickListener(listener);
        return t;
    }

    private void refreshHomeStatus() {
        homeRouterIp.setText(getGateway());
        String ssid = currentSsid();
        homeWifiName.setText(ssid != null ? ssid : "شبكة الواي فاي الحالية");
        int rssi = currentRssi();
        homeSignal.setText(rssi != Integer.MIN_VALUE
                ? "قوة الإشارة: " + rssi + " dBm (" + signalLabel(rssi) + ")"
                : "قوة الإشارة: —");
    }

    private String currentSsid() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm.getConnectionInfo();
            String ssid = info.getSSID();
            if (ssid != null && !ssid.equals("<unknown ssid>") && !ssid.equals("0x")) {
                return ssid.replace("\"", "");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private int currentRssi() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int rssi = wm.getConnectionInfo().getRssi();
            if (rssi != 0 && rssi != -127) return rssi;
        } catch (Exception ignored) {}
        return Integer.MIN_VALUE;
    }

    private String signalLabel(int rssi) {
        if (rssi >= -50) return "ممتازة";
        if (rssi >= -60) return "قوية";
        if (rssi >= -70) return "متوسطة";
        return "ضعيفة";
    }

    private void showSignalStrength() {
        int rssi = currentRssi();
        refreshHomeStatus();
        String msg = rssi != Integer.MIN_VALUE
                ? "قوة إشارة الواي فاي دلوقتي: " + rssi + " dBm (" + signalLabel(rssi) + ")"
                : "مش قادر أقرأ قوة الإشارة، اتأكد إنك متصل بواي فاي البيت.";
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    // ---------- الأجهزة (dark) ----------

    private LinearLayout buildDevicesScreen() {
        LinearLayout content = new LinearLayout(this);
        content.setBackgroundColor(NAVY);
        addTitle(content, "الأجهزة المتصلة", null, TEXT_ON_DARK, TEXT_ON_DARK_MUTED);
        devicesSubtitle = text("لسه ما عملناش فحص للشبكة", 14, TEXT_ON_DARK_MUTED, false);
        devicesSubtitle.setPadding(dp(20), 0, dp(20), dp(4));
        content.addView(devicesSubtitle);

        // New-device alert banner area
        LinearLayout banner = card(NAVY_CARD);
        TextView bannerTitle = text("🔔 تنبيه الأجهزة الجديدة", 16, TEXT_ON_DARK, true);
        newDeviceBanner = text("بعد أول فحص هنحفظ أجهزتك المعروفة، ولو جهاز جديد دخل الشبكة هيظهر التنبيه هنا.",
                14, TEXT_ON_DARK_MUTED, false);
        banner.addView(bannerTitle);
        banner.addView(newDeviceBanner);
        content.addView(banner);


        // إضافة جهاز بالـ MAC (قائمة السماح)
        LinearLayout macCard = card(NAVY_CARD);
        macCard.addView(text("➕ السماح لجهاز جديد بالـ MAC", 16, TEXT_ON_DARK, true));
        macCard.addView(text("راوترك شغال بوضع السماح، فأي جهاز جديد لازم الـ MAC بتاعه يتضاف للقائمة الأول عشان يدخل. اكتبه هنا وهنوصلك لصفحة الإضافة والـ MAC منسوخ جاهز للصق.", 14, TEXT_ON_DARK_MUTED, false));
        EditText macInput = new EditText(this);
        macInput.setHint("AA:BB:CC:DD:EE:FF");
        macInput.setTextColor(TEXT_ON_DARK);
        macInput.setHintTextColor(TEXT_ON_DARK_MUTED);
        macInput.setBackground(outlined(0xFF2A4A63, NAVY, 12));
        macInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams macLp = new LinearLayout.LayoutParams(-1, -2);
        macLp.setMargins(0, dp(10), 0, dp(4));
        macInput.setLayoutParams(macLp);
        macCard.addView(macInput);
        Button addMac = new Button(this);
        addMac.setText("إضافة الجهاز ده");
        addMac.setTextColor(Color.WHITE);
        addMac.setTypeface(Typeface.DEFAULT_BOLD);
        addMac.setAllCaps(false);
        addMac.setBackground(rounded(TEAL, 14));
        addMac.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(-1, -2);
        addLp.setMargins(0, dp(8), 0, 0);
        addMac.setLayoutParams(addLp);
        addMac.setOnClickListener(v -> {
            String raw = macInput.getText().toString().trim().toUpperCase(Locale.US)
                    .replace("-", ":").replace(" ", "");
            String hex = raw.replace(":", "");
            if (!hex.matches("[0-9A-F]{12}")) {
                Toast.makeText(this, "الـ MAC مش مظبوط، لازم 12 رقم وحرف زي AA:BB:CC:DD:EE:FF", Toast.LENGTH_LONG).show();
                return;
            }
            StringBuilder mac = new StringBuilder();
            for (int i = 0; i < 12; i += 2) {
                if (i > 0) mac.append(":");
                mac.append(hex.substring(i, i + 2));
            }
            saveMacEntry(mac.toString(), null);
            renderMacList();
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("mac", mac.toString()));
            openRouterPage(
                "إضافة جهاز جديد: الـ MAC " + mac + " اتنسخ جاهز. هنوصلك لصفحة WI-FI > MAC Authentication. "
                + "في خانة MAC address الصق الـ MAC (دوس مطولاً واختار لصق)، وبعدين اضغط Add، وبعدها Apply settings بنفسك. "
                + "اتأكد إن الوضع على Only allow listed MACs زي ما هو، وما تغيروش.",
                "WI-FI", "MAC Authentication");
        });
        macCard.addView(addMac);

        // تشغيل/إلغاء الوايت ليست
        LinearLayout wlRow = new LinearLayout(this);
        wlRow.setOrientation(LinearLayout.HORIZONTAL);
        wlRow.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        Button wlOff = new Button(this);
        wlOff.setText("إلغاء الوايت ليست");
        wlOff.setTextColor(Color.WHITE);
        wlOff.setTypeface(Typeface.DEFAULT_BOLD);
        wlOff.setAllCaps(false);
        wlOff.setBackground(rounded(RED, 14));
        wlOff.setPadding(dp(8), dp(12), dp(8), dp(12));
        LinearLayout.LayoutParams wlLp = new LinearLayout.LayoutParams(0, -2, 1);
        wlLp.setMargins(0, dp(10), dp(4), 0);
        wlOff.setLayoutParams(wlLp);
        wlOff.setOnClickListener(v -> confirmThen(
            "إلغاء الوايت ليست؟",
            "كده أي جهاز معاه باسورد الواي فاي هيدخل الشبكة عادي من غير ما تضيف الـ MAC بتاعه. القائمة اللي حاططها هتفضل محفوظة في الراوتر وتقدر ترجع تشغلها تاني.",
            () -> directRouterAction("whitelist_off", "", "بنلغي الوايت ليست، الأجهزة هتدخل بالباسورد عادي.", "WI-FI", "MAC Authentication")));
        wlRow.addView(wlOff);
        Button wlOn = new Button(this);
        wlOn.setText("تشغيل الوايت ليست");
        wlOn.setTextColor(Color.WHITE);
        wlOn.setTypeface(Typeface.DEFAULT_BOLD);
        wlOn.setAllCaps(false);
        wlOn.setBackground(rounded(TEAL, 14));
        wlOn.setPadding(dp(8), dp(12), dp(8), dp(12));
        LinearLayout.LayoutParams wlLp2 = new LinearLayout.LayoutParams(0, -2, 1);
        wlLp2.setMargins(dp(4), dp(10), 0, 0);
        wlOn.setLayoutParams(wlLp2);
        wlOn.setOnClickListener(v -> confirmThen(
            "تشغيل الوايت ليست تاني؟",
            "كده بس الأجهزة اللي الـ MAC بتاعها في القائمة هي اللي هتدخل، وأي جهاز تاني هيفصل حتى لو معاه الباسورد. اتأكد إن موبايلك نفسه في القائمة قبل ما تشغلها عشان ما تقفلش على نفسك.",
            () -> directRouterAction("whitelist_on", "", "بنشغل الوايت ليست، بس الأجهزة المسموح لها هتدخل.", "WI-FI", "MAC Authentication")));
        wlRow.addView(wlOn);
        macCard.addView(wlRow);
        macCard.addView(text("الأجهزة المسموح لها عندك", 15, TEXT_ON_DARK, true));
        macListBox = new LinearLayout(this);
        macListBox.setOrientation(LinearLayout.VERTICAL);
        macListBox.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        macCard.addView(macListBox);
        content.addView(macCard);
        renderMacList();

        scanButton = tealButton("فحص الشبكة دلوقتي", v -> scanDevices());
        content.addView(scanButton);
        scanProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        scanProgress.setIndeterminate(true);
        scanProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(6));
        plp.setMargins(dp(20), dp(4), dp(20), dp(4));
        scanProgress.setLayoutParams(plp);
        content.addView(scanProgress);
        content.addView(outlinedButton("استيراد أسماء الأجهزة من الراوتر ⬇", v -> {
            importMode = true;
            openRouterPage(
                "استيراد الأسماء: سجل دخول لصفحة الراوتر، وهنوصلك لصفحة STATUS > Active clients اللي فيها أسماء موديلات الأجهزة. "
                + "استنى الصفحة تحمل، والتطبيق هيقرأ الأسماء والـ MAC لوحده ويحفظها، وبعدين اقفل الصفحة واعمل فحص تاني.",
                "STATUS", "Active clients");
        }));

        connectedNowTitle = text("الأجهزة المتصلة دلوقتي", 17, TEXT_ON_DARK, true);
        connectedNowTitle.setPadding(dp(20), dp(14), dp(20), dp(2));
        content.addView(connectedNowTitle);
        TextView connectedHint = text("دوس فحص الشبكة عشان تظهر الأجهزة المتصلة في اللحظة دي، والجديد منها هيظهر بالأحمر.", 13, TEXT_ON_DARK_MUTED, false);
        connectedHint.setPadding(dp(20), 0, dp(20), dp(4));
        content.addView(connectedHint);
        devicesList = new LinearLayout(this);
        devicesList.setOrientation(LinearLayout.VERTICAL);
        devicesList.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        content.addView(devicesList);
        TextView blockedTitle = text("الأجهزة المحظورة", 17, TEXT_ON_DARK, true);
        blockedTitle.setPadding(dp(20), dp(16), dp(20), dp(2));
        content.addView(blockedTitle);
        blockedBox = new LinearLayout(this);
        blockedBox.setOrientation(LinearLayout.VERTICAL);
        blockedBox.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        blockedBox.setPadding(dp(16), 0, dp(16), 0);
        content.addView(blockedBox);
        renderBlocked();

        TextView note = text("ملحوظة: بعض الأجهزة (خصوصاً الموبايلات) ممكن ما تردش على الفحص، والقائمة الأدق دايماً هي صفحة الراوتر نفسها (Connected Devices / DHCP Client List).",
                13, TEXT_ON_DARK_MUTED, false);
        note.setPadding(dp(20), dp(10), dp(20), 0);
        content.addView(note);

        LinearLayout screen = screenScroll(content);
        screen.setBackgroundColor(NAVY);
        return screen;
    }

    private void renderDevices(List<String> ips, Map<String, String> names, Map<String, String> macs) {
        devicesList.removeAllViews();
        for (String ip : ips) {
            boolean isNew = newDeviceIps.contains(ip);
            LinearLayout row = card(isNew ? 0xFF4A1620 : NAVY_CARD);
            if (isNew) row.setBackground(outlined(RED, 0xFF4A1620, 20));
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.VERTICAL);
            line.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            String macForName = macs.get(ip);
            String customName = getSharedPreferences("router_manager", MODE_PRIVATE)
                    .getString("name_" + (macForName != null ? macForName : ip), null);
            String name = names.get(ip);
            texts.addView(text((isNew ? "🔴 جهاز جديد — " : "") + (customName != null ? customName : (name != null ? name : "جهاز")), 16, isNew ? 0xFFFF8A80 : TEXT_ON_DARK, true));
            texts.addView(text(ip, 14, TEXT_ON_DARK_MUTED, false));
            String mac = macs.get(ip);
            if (mac != null) texts.addView(text(mac, 12, TEXT_ON_DARK_MUTED, false));
            line.addView(texts, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

            Button block = new Button(this);
            block.setText("حظر");
            block.setTextColor(RED);
            block.setAllCaps(false);
            block.setBackground(outlined(RED, NAVY_CARD, 12));
            block.setPadding(dp(18), dp(6), dp(18), dp(6));
            final String deviceIp = ip;
            final String deviceMac = mac;
            final String blockName = customName != null ? customName : (name != null ? name : "جهاز");
            block.setOnClickListener(v -> confirmThen(
                    "حظر الجهاز ده؟",
                    "الجهاز هيفصل ومش هيعرف يدخل تاني، وهيظهر في قائمة الأجهزة المحظورة وتقدر ترجعه منها في أي وقت بزرار واحد.",
                    () -> {
                        String macToBlock = deviceMac;
                        if (macToBlock == null) {
                            for (String[] e : macEntries()) {
                                if (e[1].equals(blockName)) { macToBlock = e[0]; break; }
                            }
                        }
                        if (macToBlock == null) {
                            Toast.makeText(this, "اعمل استيراد أسماء الأجهزة من الراوتر الأول عشان أعرف الـ MAC بتاعه", Toast.LENGTH_LONG).show();
                            return;
                        }
                        addBlocked(macToBlock, blockName);
                        removeMacEntry(macToBlock);
                        renderBlocked();
                        renderMacList();
                        directRouterAction("blockmac", macToBlock,
                            "بنحظر الجهاز " + blockName + ".",
                            "WI-FI", "MAC Authentication");
                    }));
            block.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
            btnRow.addView(block);
            Button rename = new Button(this);
            rename.setText("تسمية");
            rename.setTextColor(TEXT_ON_DARK);
            rename.setAllCaps(false);
            rename.setBackground(outlined(TEAL, NAVY_CARD, 12));
            rename.setPadding(dp(14), dp(6), dp(14), dp(6));
            final String nameKey = "name_" + (mac != null ? mac : ip);
            rename.setOnClickListener(v -> {
                EditText input = new EditText(this);
                input.setHint("مثال: موبايل بهاء");
                new AlertDialog.Builder(this)
                        .setTitle("تسمية الجهاز " + deviceIp)
                        .setView(input)
                        .setPositiveButton("حفظ", (d, w) -> {
                            String value = input.getText().toString().trim();
                            if (!value.isEmpty()) {
                                getSharedPreferences("router_manager", MODE_PRIVATE)
                                        .edit().putString(nameKey, value).apply();
                                Toast.makeText(this, "اتحفظ الاسم، هيظهر في الفحص الجاي", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("إلغاء", null)
                        .show();
            });
            rename.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
            btnRow.addView(rename);
            line.addView(btnRow);
            row.addView(line);
            devicesList.addView(row);
        }
    }

    // ---------- اختبار السرعة ----------

    private LinearLayout buildSpeedScreen() {
        LinearLayout content = new LinearLayout(this);
        addTitle(content, "اختبار السرعة", "قياس التنزيل والرفع والبينغ", TEXT_DARK, TEXT_MUTED);

        LinearLayout big = card(CARD_BG);
        TextView bigLabel = text("سرعة التنزيل", 15, TEXT_MUTED, false);
        bigLabel.setGravity(Gravity.CENTER);
        bigDownload = text("—", 56, TEXT_ON_DARK, true);
        bigDownload.setGravity(Gravity.CENTER);
        TextView unit = text("Mbps", 16, TEAL, true);
        unit.setGravity(Gravity.CENTER);
        big.addView(bigLabel);
        big.addView(bigDownload);
        big.addView(unit);
        content.addView(big);

        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(dp(12), dp(4), dp(12), dp(4));
        cards.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        downloadValue = text("—", 17, TEXT_DARK, true);
        pingValue = text("—", 17, TEXT_DARK, true);
        uploadValue = text("—", 17, TEXT_DARK, true);
        cards.addView(speedCard("↓ التنزيل", downloadValue));
        cards.addView(speedCard("∿ البينغ", pingValue));
        cards.addView(speedCard("↑ الرفع", uploadValue));
        content.addView(cards);

        startSpeedButton = tealButton("ابدأ الاختبار ▶", v -> speedTest());
        content.addView(startSpeedButton);
        speedStatus = text("القياس بياخد حوالي 15 ثانية وبيستهلك حوالي 12 ميجا من الباقة لو انت على بيانات الموبايل.",
                13, TEXT_MUTED, false);
        speedStatus.setPadding(dp(20), dp(6), dp(20), 0);
        content.addView(speedStatus);
        speedHistory = text(loadSpeedHistory(), 13, TEXT_MUTED, false);
        speedHistory.setPadding(dp(20), dp(10), dp(20), 0);
        content.addView(speedHistory);
        content.addView(outlinedButton("نسخة احتياطية من إعدادات الراوتر", v -> openRouterPage(
                "النسخة الاحتياطية: هنوصلك لصفحة SYSTEM > Reboot/Restore. اضغط Save عشان تنزل ملف الإعدادات على موبايلك، واحتفظ بيه. الاسترجاع من نفس الصفحة بـ Load settings. ما تضغطش Restore device إلا لو عايز ترجع لضبط المصنع.",
                "SYSTEM", "Reboot/Restore")));

        return screenScroll(content);
    }

    private String loadSpeedHistory() {
        String history = getSharedPreferences("router_manager", MODE_PRIVATE).getString("speed_history", "");
        return history.isEmpty() ? "سجل قياسات السرعة هيظهر هنا بعد أول اختبار."
                : "آخر قياسات السرعة:\n" + history;
    }

    private void saveSpeedHistory(double download, double upload, long pingMs) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        String stamp = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
        String entry = stamp + " — تنزيل " + String.format(Locale.US, "%.0f", download)
                + " / رفع " + String.format(Locale.US, "%.0f", upload) + " Mbps — بينغ " + pingMs + " ms";
        String old = prefs.getString("speed_history", "");
        String[] lines = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder sb = new StringBuilder(entry);
        for (int i = 0; i < Math.min(lines.length, 4); i++) sb.append("\n").append(lines[i]);
        prefs.edit().putString("speed_history", sb.toString()).apply();
        runOnUiThread(() -> speedHistory.setText(loadSpeedHistory()));
    }

    private LinearLayout speedCard(String label, TextView value) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setBackground(rounded(CARD_BG, 18));
        c.setPadding(dp(6), dp(14), dp(6), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        c.setLayoutParams(lp);
        TextView l = text(label, 14, TEXT_MUTED, false);
        l.setGravity(Gravity.CENTER);
        value.setGravity(Gravity.CENTER);
        c.addView(l);
        c.addView(value);
        return c;
    }

    // ---------- الإعدادات ----------

    private LinearLayout buildSettingsScreen() {
        LinearLayout content = new LinearLayout(this);
        addTitle(content, "الإعدادات", "إعدادات الاتصال بالراوتر", TEXT_DARK, TEXT_MUTED);
        LinearLayout passCard = card(CARD_BG);
        passCard.addView(text("باسورد الراوتر للتحكم المباشر", 16, TEXT_DARK, true));
        passCard.addView(text("اكتبه مرة واحدة ويتحفظ على موبايلك بس، عشان التطبيق يسجل دخول ويعمل التغييرات لوحده من غير ما تفتح صفحة الراوتر.", 13, TEXT_MUTED, false));
        EditText adminPassInput = new EditText(this);
        adminPassInput.setHint("باسورد صفحة الراوتر");
        adminPassInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        adminPassInput.setText(adminPassword());
        passCard.addView(adminPassInput);
        passCard.addView(tealButton("حفظ باسورد الراوتر", v -> {
            getSharedPreferences("router_manager", MODE_PRIVATE).edit()
                .putString("admin_pass", adminPassInput.getText().toString()).apply();
            Toast.makeText(this, "اتحفظ ✓ دلوقتي التحكم هيبقى مباشر", Toast.LENGTH_SHORT).show();
        }));
        content.addView(passCard);

        LinearLayout gatewayCard = card(CARD_BG);
        gatewayCard.addView(text("عنوان IP الراوتر (Gateway)", 15, TEXT_DARK, true));
        gatewayInput = new EditText(this);
        gatewayInput.setHint("192.168.1.1");
        gatewayInput.setText(gatewayIp);
        gatewayInput.setTextColor(TEXT_DARK);
        gatewayInput.setBackground(outlined(0xFF2A4A63, BG, 12));
        gatewayInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(-1, -2);
        inputLp.setMargins(0, dp(10), 0, dp(4));
        gatewayInput.setLayoutParams(inputLp);
        gatewayCard.addView(gatewayInput);
        content.addView(gatewayCard);

        content.addView(tealButton("حفظ عنوان الراوتر", v -> {
            String value = gatewayInput.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "اكتب عنوان IP الراوتر الأول", Toast.LENGTH_SHORT).show();
                return;
            }
            gatewayIp = value;
            refreshHomeStatus();
            Toast.makeText(this, "اتحفظ: " + gatewayIp, Toast.LENGTH_SHORT).show();
        }));
        content.addView(outlinedButton("اكتشاف تلقائي من الواي فاي", v -> {
            gatewayIp = detectGateway();
            gatewayInput.setText(gatewayIp);
            refreshHomeStatus();
            Toast.makeText(this, "الراوتر على: " + gatewayIp, Toast.LENGTH_SHORT).show();
        }));
        content.addView(outlinedButton("فتح صفحة الراوتر", v -> openRouterPage(passwordSteps())));
        content.addView(tealButton("فحص التحديثات ⬇", v -> checkForUpdate(true)));
        content.addView(text("إصدار التطبيق: " + appVersion(), 13, TEXT_MUTED, false));
        content.addView(tealButton("اختبار سرعة تلقائي يومي: " + (prefOn("auto_speed_enabled") ? "شغال ✓" : "مقفول"), v -> {
            boolean on = !prefOn("auto_speed_enabled");
            setPref("auto_speed_enabled", on);
            if (on) { requestNotifyPermission(); scheduleAutoSpeed(); }
            else WorkManager.getInstance(this).cancelUniqueWork("auto_speed");
            Toast.makeText(this, on ? "اختبار السرعة التلقائي اشتغل، هيقيس مرة كل يوم ويبعت لك النتيجة" : "اختبار السرعة التلقائي اتقفل", Toast.LENGTH_LONG).show();
            recreate();
        }));


        return screenScroll(content);
    }

    // ---------- حسابي ----------

    private LinearLayout buildAccountScreen() {
        LinearLayout content = new LinearLayout(this);
        addTitle(content, "حسابي", "معلومات الشبكة والراوتر", TEXT_DARK, TEXT_MUTED);

        LinearLayout info = card(CARD_BG);
        info.addView(text("الراوتر", 15, TEXT_MUTED, false));
        info.addView(text("Innbox G83 — WE فايبر GPON", 18, TEXT_DARK, true));
        info.addView(text("صفحة الإدارة: https://192.168.1.1", 14, TEXT_MUTED, false));
        content.addView(info);

        LinearLayout security = card(TEAL_LIGHT);
        security.addView(text("🛡 متصل وآمن", 16, TEXT_DARK, true));
        security.addView(text("بيانات دخول الراوتر مش بتتخزن في التطبيق، وبتتكتب في صفحة الراوتر على موبايلك بس. خلي باسورد الأدمن مختلف عن باسورد الواي فاي.",
                14, TEXT_DARK, false));
        content.addView(security);

        content.addView(outlinedButton("فتح صفحة الراوتر", v -> openRouterPage(passwordSteps())));
        return screenScroll(content);
    }

    // ---------- router admin overlay ----------

    private LinearLayout buildRouterOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(NAVY);
        header.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView title = text("صفحة الراوتر — Innbox G83", 18, TEXT_ON_DARK, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = new Button(this);
        close.setText("إغلاق ✕");
        close.setTextColor(TEXT_ON_DARK);
        close.setAllCaps(false);
        close.setBackground(rounded(TEAL, 12));
        close.setOnClickListener(v -> routerOverlay.setVisibility(View.GONE));
        Button importNow = new Button(this);
        importNow.setText("استيراد الأسماء ⬇");
        importNow.setTextColor(Color.WHITE);
        importNow.setAllCaps(false);
        importNow.setBackground(rounded(TEAL, 12));
        importNow.setOnClickListener(v -> {
            importMode = true;
            webView.evaluateJavascript(
                "(function(){var t='';function walk(w){try{t+=w.document.body.innerText+'\\n';for(var i=0;i<w.frames.length;i++)walk(w.frames[i]);}catch(e){}}walk(window);try{RawtaryBridge.onRouterText(t);}catch(e){}})()",
                null);
            Toast.makeText(this, "بقرأ أسماء الأجهزة من الصفحة...", Toast.LENGTH_SHORT).show();
        });
        Button dumpBtn = new Button(this);
        dumpBtn.setText("تشخيص");
        dumpBtn.setTextColor(Color.WHITE);
        dumpBtn.setAllCaps(false);
        dumpBtn.setBackground(rounded(TEAL, 12));
        dumpBtn.setOnClickListener(v -> webView.evaluateJavascript(
            "(function(){var out='URL:'+location.href+'\\n';function walk(w){try{out+='FRAME:'+w.location.href+'\\n';"
            + "var ins=w.document.querySelectorAll('input,select,button');"
            + "for(var i=0;i<ins.length;i++){out+=ins[i].tagName+' type='+(ins[i].type||'')+' name='+(ins[i].name||'')+' id='+(ins[i].id||'')+' checked='+(ins[i].checked||'')+' text='+((ins[i].innerText||ins[i].value||'')+'').trim().slice(0,40)+'\\n';}"
            + "for(var k=0;k<w.frames.length;k++)walk(w.frames[k]);}catch(e){out+='ERR '+e+'\\n';}}walk(window);"
            + "try{RawtaryBridge.onDump(out);}catch(e){}})()",
            null));
        header.addView(dumpBtn);
        header.addView(importNow);
        header.addView(close);
        overlay.addView(header);

        routerSteps = text("", 14, TEXT_DARK, false);
        routerSteps.setPadding(dp(16), dp(12), dp(16), dp(12));
        ScrollView stepsScroll = new ScrollView(this);
        stepsScroll.addView(routerSteps);
        overlay.addView(stepsScroll, new LinearLayout.LayoutParams(-1, dp(170)));

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface public void onRouterText(String bodyText) {
                importRouterDevices(bodyText);
            }
            @JavascriptInterface public void onRouterRows(String rows) {
                importRouterRows(rows);
            }
            @JavascriptInterface public void onDump(String dump) {
                runOnUiThread(() -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("dump", dump));
                    Toast.makeText(MainActivity.this, "اتنسخ التشخيص، الصقه في الشات", Toast.LENGTH_LONG).show();
                });
            }
            @JavascriptInterface public void onNavLog(String msg) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
            }
            @JavascriptInterface public void onNavDone() {
                pendingClicks = new String[0];
            }
            @JavascriptInterface public void onDirectDone(String action) {
                directAction = null;
                runOnUiThread(() -> {
                    if (directProgress != null) directProgress.dismiss();
                    routerOverlay.setAlpha(1f);
                    routerOverlay.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this, "اتعملت بنجاح ✓", Toast.LENGTH_LONG).show();
                });
            }
        }, "RawtaryBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                runPendingClicks();
                autoLoginJs(view);
                if (directAction != null) runDirectActionJs(view);
                if (importMode) {
                    view.postDelayed(() -> view.evaluateJavascript(
                        "(function(){var t='';function walk(w){try{t+=w.document.body.innerText+'\n';for(var i=0;i<w.frames.length;i++)walk(w.frames[i]);}catch(e){}}walk(window);try{RawtaryBridge.onRouterText(t);}catch(e){}try{var rows='';function wr(w){try{var trs=w.document.querySelectorAll('tr');for(var i=0;i<trs.length;i++){var cells=trs[i].querySelectorAll('td,th');var parts=[];for(var j=0;j<cells.length;j++)parts.push(cells[j].innerText.trim());if(parts.length)rows+=parts.join('|')+'\\n';}for(var k=0;k<w.frames.length;k++)wr(w.frames[k]);}catch(e){}}wr(window);RawtaryBridge.onRouterRows(rows);}catch(e){}if(!window.__rawtaryTimer){window.__rawtaryTimer=setInterval(function(){var t2='';function w2(w){try{t2+=w.document.body.innerText+'\\n';for(var i=0;i<w.frames.length;i++)w2(w.frames[i]);}catch(e){}}w2(window);try{RawtaryBridge.onRouterText(t2);}catch(e){}},3000);}})()",
                        null), 2500);
                    view.postDelayed(() -> view.evaluateJavascript(
                        "(function(){var t='';function walk(w){try{t+=w.document.body.innerText+'\n';for(var i=0;i<w.frames.length;i++)walk(w.frames[i]);}catch(e){}}walk(window);try{RawtaryBridge.onRouterText(t);}catch(e){}try{var rows='';function wr(w){try{var trs=w.document.querySelectorAll('tr');for(var i=0;i<trs.length;i++){var cells=trs[i].querySelectorAll('td,th');var parts=[];for(var j=0;j<cells.length;j++)parts.push(cells[j].innerText.trim());if(parts.length)rows+=parts.join('|')+'\\n';}for(var k=0;k<w.frames.length;k++)wr(w.frames[k]);}catch(e){}}wr(window);RawtaryBridge.onRouterRows(rows);}catch(e){}if(!window.__rawtaryTimer){window.__rawtaryTimer=setInterval(function(){var t2='';function w2(w){try{t2+=w.document.body.innerText+'\\n';for(var i=0;i<w.frames.length;i++)w2(w.frames[i]);}catch(e){}}w2(window);try{RawtaryBridge.onRouterText(t2);}catch(e){}},3000);}})()",
                        null), 6000);
                }
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // Innbox G83 uses a self-signed certificate on https://192.168.1.1
                if (error.getUrl() != null && error.getUrl().contains("192.168.1.1")) handler.proceed();
                else handler.cancel();
            }
        });
        overlay.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
        return overlay;
    }

    private String passwordSteps() {
        return "تغيير باسورد الواي فاي: هنوصلك لصفحة WI-FI > 2.4 GHz. غير خانة Pre-shared key واضغط Apply settings بنفسك.\n"
                + "لو شبكة 5 GHz شغالة عندك، غير باسوردها من WI-FI > 5 GHz كمان.\n"
                + "تنبيه: أول ما تغير الباسورد، كل الأجهزة هتفصل ولازم توصلها بالباسورد الجديد.";
    }

    private void confirmThen(String title, String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("تمام، كمّل", (d, w) -> action.run())
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void openRouterPage(String actionSteps, String... clickPath) {
        String gateway = getGateway();
        pendingClicks = clickPath;
        routerSteps.setText(actionSteps);
        routerOverlay.setVisibility(View.VISIBLE);
        webView.loadUrl("https://" + gateway);
    }

    /** Clicks menu items by visible text, one per page load, to walk the router menus. */
    private void runPendingClicks() {
        if (pendingClicks.length == 0) return;
        StringBuilder targets = new StringBuilder("[");
        for (int i = 0; i < pendingClicks.length; i++) {
            if (i > 0) targets.append(",");
            targets.append(org.json.JSONObject.quote(pendingClicks[i]));
        }
        targets.append("]");
        String js = "(function(){var targets=" + targets + ";var idx=0;var tries=0;"
            + "function docs(){var out=[];function walk(w){try{out.push(w.document);for(var i=0;i<w.frames.length;i++)walk(w.frames[i]);}catch(e){}}walk(window);return out;}"
            + "function clickTarget(t){var ds=docs();for(var d=0;d<ds.length;d++){"
            + "var els=ds[d].querySelectorAll('a,button,li,td,span,div');var best=null;"
            + "for(var i=0;i<els.length;i++){var e=els[i];var tx=e.textContent.trim();"
            + "var hay=(tx+' '+(e.getAttribute&&((e.getAttribute('href')||'')+' '+(e.getAttribute('title')||'')+' '+(e.getAttribute('alt')||'')))).toLowerCase();if(hay.indexOf(t.toLowerCase())>=0&&tx.length<40){if(e.children.length===0){best=e;break;}if(!best)best=e;}}"
            + "if(best){var r=best.getBoundingClientRect();var cx=r.left+r.width/2,cy=r.top+r.height/2;var ds2=docs();for(var dd=0;dd<ds2.length;dd++){try{var at=ds2[dd].elementFromPoint(cx,cy);if(at){at.dispatchEvent(new MouseEvent('mousedown',{bubbles:true,clientX:cx,clientY:cy}));at.dispatchEvent(new MouseEvent('mouseup',{bubbles:true,clientX:cx,clientY:cy}));at.click();}}catch(e){}}var el=best;for(var up=0;up<4&&el;up++){try{el.click();}catch(e){}el=el.parentElement;}return true;}}return false;}"
            + "var timer=setInterval(function(){tries++;"
            + "if(idx>=targets.length){clearInterval(timer);try{RawtaryBridge.onNavDone();}catch(e){}return;}if(tries>40){clearInterval(timer);return;}"
            + "if(clickTarget(targets[idx])){try{RawtaryBridge.onNavLog('دست على '+targets[idx]);}catch(e){}idx++;tries=0;}else if(tries==20){try{RawtaryBridge.onNavLog('مش لاقي '+targets[idx]);}catch(e){}}"
            + "},1500);})()";
        webView.postDelayed(() -> webView.evaluateJavascript(js, null), 1000);
    }

    private String getGateway() {
        if (gatewayInput != null) {
            String value = gatewayInput.getText().toString().trim();
            if (!value.isEmpty()) gatewayIp = value;
        }
        return gatewayIp;
    }

    private String detectGateway() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            DhcpInfo dhcp = wm.getDhcpInfo();
            int ip = dhcp.gateway;
            if (ip == 0) return "192.168.1.1";
            return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
        } catch (Exception e) {
            return "192.168.1.1";
        }
    }

    private void scanDevices() {
        String gateway = getGateway();
        if (!gateway.contains(".")) {
            Toast.makeText(this, "عنوان الراوتر مش مظبوط، راجعه من الإعدادات", Toast.LENGTH_LONG).show();
            return;
        }
        String prefix = gateway.substring(0, gateway.lastIndexOf('.') + 1);
        devicesSubtitle.setText("بفحص الشبكة... استنى شوية");
        scanProgress.setVisibility(View.VISIBLE);
        scanButton.setEnabled(false);
        scanButton.setText("جاري الفحص...");
        pool.execute(() -> {
            List<Future<String[]>> futures = new ArrayList<>();
            for (int i = 1; i <= 254; i++) {
                final String ip = prefix + i;
                futures.add(pool.submit(() -> {
                    try {
                        InetAddress addr = InetAddress.getByName(ip);
                        if (addr.isReachable(400)) {
                            String name = addr.getCanonicalHostName();
                            return new String[]{ip, name.equals(ip) ? null : name};
                        }
                    } catch (Exception ignored) {}
                    return null;
                }));
            }
            List<String> found = new ArrayList<>();
            Map<String, String> names = new HashMap<>();
            for (Future<String[]> f : futures) {
                try {
                    String[] r = f.get(3, TimeUnit.SECONDS);
                    if (r != null) {
                        found.add(r[0]);
                        if (r[1] != null) names.put(r[0], r[1]);
                    }
                } catch (Exception ignored) {}
            }
            Collections.sort(found, (a, b) -> {
                int la = Integer.parseInt(a.substring(a.lastIndexOf('.') + 1));
                int lb = Integer.parseInt(b.substring(b.lastIndexOf('.') + 1));
                return Integer.compare(la, lb);
            });
            Map<String, String> macs = readArpTable();
            for (String ip : found) {
                if (!names.containsKey(ip)) {
                    String vendor = vendorForMac(macs.get(ip));
                    if (vendor != null) names.put(ip, vendor);
                }
            }
            runOnUiThread(() -> {
                scanProgress.setVisibility(View.GONE);
                scanButton.setEnabled(true);
                scanButton.setText("فحص الشبكة دلوقتي");
                devicesSubtitle.setText("الأجهزة اللي ردت على الشبكة: " + found.size());
                String scanTime = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
                connectedNowTitle.setText("الأجهزة المتصلة دلوقتي (" + found.size() + ") — آخر فحص " + scanTime);
                homeDeviceCount.setText("الأجهزة المتصلة: " + found.size());
                updateNewDeviceBanner(found);
                renderDevices(found, names, macs);
            });
        });
    }

    private void updateNewDeviceBanner(List<String> found) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        Set<String> known = prefs.getStringSet("known_ips", null);
        if (known == null) {
            prefs.edit().putStringSet("known_ips", new HashSet<>(found)).apply();
            newDeviceBanner.setText("تم حفظ الأجهزة الحالية (" + found.size() + ") كقائمة معروفة. لو جهاز جديد دخل الشبكة بعد كده، التنبيه هيظهر هنا.");
            return;
        }
        List<String> newOnes = new ArrayList<>();
        for (String ip : found) if (!known.contains(ip)) newOnes.add(ip);
        newDeviceIps.clear();
        newDeviceIps.addAll(newOnes);
        if (newOnes.isEmpty()) {
            newDeviceBanner.setText("مفيش أجهزة جديدة من آخر فحص. شبكتك زي ما هي.");
        } else {
            newDeviceBanner.setText("جهاز جديد دخل الشبكة: " + String.join("، ", newOnes)
                    + " — هتلاقيه مميز بالأحمر تحت. لو مش جهازك، غير باسورد الواي فاي من صفحة الراوتر.");
            Set<String> updated = new HashSet<>(known);
            updated.addAll(found);
            prefs.edit().putStringSet("known_ips", updated).apply();
        }
    }

    private Map<String, String> readArpTable() {
        Map<String, String> macs = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            String line;
            br.readLine();
            while ((line = br.readLine()) != null) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length >= 4 && !parts[3].equals("00:00:00:00:00:00")) {
                    macs.put(parts[0], parts[3].toUpperCase(Locale.US));
                }
            }
        } catch (Exception ignored) {}
        if (macs.isEmpty()) {
            try {
                Process proc = Runtime.getRuntime().exec(new String[]{"ip", "neigh", "show"});
                BufferedReader br = new BufferedReader(new java.io.InputStreamReader(proc.getInputStream()));
                String line;
                java.util.regex.Pattern pat = java.util.regex.Pattern.compile(
                        "(\\d+\\.\\d+\\.\\d+\\.\\d+).*lladdr ([0-9a-fA-F:]{17})");
                while ((line = br.readLine()) != null) {
                    java.util.regex.Matcher m = pat.matcher(line);
                    if (m.find()) macs.put(m.group(1), m.group(2).toUpperCase(Locale.US));
                }
                proc.waitFor();
            } catch (Exception ignored) {}
        }
        return macs;
    }

    private String vendorForMac(String mac) {
        if (mac == null) return null;
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        String cached = prefs.getString("vendor_" + mac.substring(0, 8), null);
        if (cached != null) return cached.isEmpty() ? null : cached;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(
                    "https://api.macvendors.com/" + mac).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new java.io.InputStreamReader(conn.getInputStream()));
                String vendor = br.readLine();
                if (vendor != null && !vendor.trim().isEmpty()) {
                    prefs.edit().putString("vendor_" + mac.substring(0, 8), vendor.trim()).apply();
                    return vendor.trim();
                }
            }
        } catch (Exception ignored) {}
        prefs.edit().putString("vendor_" + mac.substring(0, 8), "").apply();
        return null;
    }

    private void speedTest() {
        if (speedRunning) return;
        speedRunning = true;
        startSpeedButton.setEnabled(false);
        startSpeedButton.setText("جاري الاختبار...");
        speedStatus.setText("بقيس السرعة... استنى حوالي 15 ثانية");
        bigDownload.setText("…");
        pool.execute(() -> {
            try {
                long t0 = System.nanoTime();
                HttpURLConnection ping = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=0").openConnection();
                ping.setConnectTimeout(5000); ping.setReadTimeout(5000);
                ping.getResponseCode(); ping.disconnect();
                long pingMs = (System.nanoTime() - t0) / 1_000_000;
                final long pingFinal = pingMs;
                runOnUiThread(() -> pingValue.setText(pingMs + " ms"));

                int bytes = 10_000_000;
                long start = System.nanoTime();
                HttpURLConnection dl = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=" + bytes).openConnection();
                dl.setConnectTimeout(10000); dl.setReadTimeout(30000);
                long total = 0;
                try (InputStream in = dl.getInputStream()) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) total += n;
                }
                double secs = (System.nanoTime() - start) / 1e9;
                double downloadMbps = total * 8 / secs / 1e6;
                runOnUiThread(() -> {
                    bigDownload.setText(String.format(Locale.US, "%.0f", downloadMbps));
                    downloadValue.setText(String.format(Locale.US, "%.1f Mbps", downloadMbps));
                    homeSpeedSummary.setText(String.format(Locale.US, "%.0f Mbps", downloadMbps));
                });

                byte[] payload = new byte[2_000_000];
                start = System.nanoTime();
                HttpURLConnection ul = (HttpURLConnection) new URL("https://speed.cloudflare.com/__up").openConnection();
                ul.setRequestMethod("POST"); ul.setDoOutput(true);
                ul.setConnectTimeout(10000); ul.setReadTimeout(30000);
                try (OutputStream out = ul.getOutputStream()) { out.write(payload); }
                ul.getResponseCode(); ul.disconnect();
                secs = (System.nanoTime() - start) / 1e9;
                double uploadMbps = payload.length * 8 / secs / 1e6;
                saveSpeedHistory(downloadMbps, uploadMbps, pingFinal);
                runOnUiThread(() -> {
                    uploadValue.setText(String.format(Locale.US, "%.1f Mbps", uploadMbps));
                    speedStatus.setText("خلص القياس. دي سرعة موبايلك على الشبكة الحالية دلوقتي.");
                    speedRunning = false;
                    startSpeedButton.setEnabled(true);
                    startSpeedButton.setText("ابدأ الاختبار ▶");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    bigDownload.setText("—");
                    speedStatus.setText("حصلت مشكلة في القياس: " + e.getMessage());
                    speedRunning = false;
                    startSpeedButton.setEnabled(true);
                    startSpeedButton.setText("ابدأ الاختبار ▶");
                });
            }
        });
    }



    private boolean prefOn(String key) {
        return getSharedPreferences("router_manager", MODE_PRIVATE).getBoolean(key, false);
    }
    private void setPref(String key, boolean value) {
        getSharedPreferences("router_manager", MODE_PRIVATE).edit().putBoolean(key, value).apply();
    }
    private void requestNotifyPermission() {
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 42);
    }
    private void scheduleMonitor() {
        Constraints c = new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build();
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(MonitorWorker.class, 15, TimeUnit.MINUTES)
                .setConstraints(c).build();
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("monitor",
                ExistingPeriodicWorkPolicy.UPDATE, req);
    }
    private void scheduleAutoSpeed() {
        Constraints c = new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build();
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(SpeedWorker.class, 24, TimeUnit.HOURS)
                .setConstraints(c).build();
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("auto_speed",
                ExistingPeriodicWorkPolicy.UPDATE, req);
    }




    private String adminPassword() {
        return getSharedPreferences("router_manager", MODE_PRIVATE).getString("admin_pass", "");
    }

    private void autoLoginJs(WebView view) {
        String pass = adminPassword();
        if (pass.isEmpty()) return;
        String js = "(function(){function walk(w){try{var ins=w.document.querySelectorAll('input');"
            + "var u=null,p=null;for(var i=0;i<ins.length;i++){var t=(ins[i].type||'').toLowerCase();"
            + "var n=((ins[i].name||'')+(ins[i].id||'')).toLowerCase();"
            + "if(t=='password')p=ins[i];else if(t=='text'||t=='')u=ins[i];}"
            + "if(p&&!p.value){if(u)u.value='admin';p.value=" + org.json.JSONObject.quote(pass) + ";"
            + "var btns=w.document.querySelectorAll('button,input[type=submit],input[type=button]');"
            + "for(var j=0;j<btns.length;j++){var tx=(btns[j].innerText||btns[j].value||'').toLowerCase();"
            + "if(tx.indexOf('login')>=0||tx.indexOf('log in')>=0||tx.indexOf('sign')>=0){btns[j].click();break;}}}"
            + "for(var k=0;k<w.frames.length;k++)walk(w.frames[k]);}catch(e){}}walk(window);})()";
        view.postDelayed(() -> view.evaluateJavascript(js, null), 1200);
    }

    private void directRouterAction(String action, String value, String steps, String... clicks) {
        if (adminPassword().isEmpty()) {
            Toast.makeText(this, "حط باسورد الراوتر الأول في الإعدادات عشان التحكم يبقى مباشر", Toast.LENGTH_LONG).show();
            showScreen(settingsScreen, 2);
            return;
        }
        directAction = action;
        directValue = value;
        openRouterPage(steps, clicks);
        routerOverlay.setAlpha(0f);
        directProgress = new android.app.ProgressDialog(this);
        directProgress.setMessage("بنفذ على الراوتر... استنى شوية");
        directProgress.setCancelable(false);
        directProgress.show();
        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        for (int delay : new int[]{3000, 6000, 9000, 12000, 16000, 20000, 25000, 30000, 40000, 50000}) {
            handler.postDelayed(() -> { if (directAction != null) runDirectActionJs(webView); }, delay);
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (directAction != null) {
                if (directProgress != null) directProgress.dismiss();
                routerOverlay.setAlpha(1f);
                Toast.makeText(this, "التنفيذ التلقائي ما كملش، كمل الخطوة بنفسك من الصفحة دي", Toast.LENGTH_LONG).show();
            }
        }, 60000);
    }

    private void runDirectActionJs(WebView view) {
        String action = directAction;
        String value = directValue == null ? "" : directValue;
        String js = "(function(){var action=" + org.json.JSONObject.quote(action)
            + ";var value=" + org.json.JSONObject.quote(value) + ";"
            + "function docs(){var out=[];function walk(w){try{out.push(w.document);for(var i=0;i<w.frames.length;i++)walk(w.frames[i]);}catch(e){}}walk(window);return out;}"
            + "function fire(el){el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}"
            + "function clickText(words){var ds=docs();for(var d=0;d<ds.length;d++){var els=ds[d].querySelectorAll('button,input[type=submit],input[type=button],a');"
            + "for(var i=0;i<els.length;i++){var tx=((els[i].innerText||els[i].value||'')+'').trim().toLowerCase();"
            + "for(var j=0;j<words.length;j++)if(tx==words[j]||tx.indexOf(words[j])>=0){els[i].click();return true;}}}return false;}"
            + "function findInput(keys,type){var ds=docs();for(var d=0;d<ds.length;d++){var ins=ds[d].querySelectorAll('input');"
            + "for(var i=0;i<ins.length;i++){var n=((ins[i].name||'')+' '+(ins[i].id||'')+' '+(ins[i].placeholder||'')).toLowerCase();"
            + "if(type&&ins[i].type!=type)continue;for(var j=0;j<keys.length;j++)if(n.indexOf(keys[j])>=0)return ins[i];}}return null;}"
            + "function byName(n){var ds=docs();for(var d=0;d<ds.length;d++){var el=ds[d].querySelector('[name=\"'+n+'\"],#'+n);if(el)return el;}return null;}"
            + "function applyBtn(){var b=byName('Wlan_Submit');if(b){b.click();return true;}return clickText(['apply settings','apply','save']);}"
            + "var done=false;"
            + "if(action=='ssid'){var el=byName('Wlan_Ssid');if(el){el.value=value;fire(el);done=applyBtn();}}"
            + "else if(action=='wifipass'){var el=byName('WlanWpa_SharedKey');if(el){el.value=value;fire(el);done=applyBtn();}}"
            + "else if(action=='hide'||action=='unhide'){var el=byName('Wlan_cbHide');if(el){if(el.checked!==(action=='hide'))el.click();el.checked=(action=='hide');fire(el);done=applyBtn();}}"
            + "try{RawtaryBridge.onNavLog(action+' done='+done);}catch(e){}"
            + "if(done){try{RawtaryBridge.onDirectDone(action);}catch(e){}}"
            + "if(!done&&action=='ssid'){var el=findInput(['ssid','network name','wlan name'],'text')||findInput(['ssid'],'');"
            + "if(el){el.value=value;fire(el);done=clickText(['apply settings','apply','save']);}}"
            + "else if(!done&&action=='wifipass'){var el=findInput(['psk','key','pass'],'password')||findInput(['psk','key'],'');"
            + "if(el){el.value=value;fire(el);done=clickText(['apply settings','apply','save']);}}"
            + "else if(!done&&(action=='hide'||action=='unhide')){var ds=docs();var label=null;"
            + "for(var d=0;d<ds.length&&!label;d++){var els=ds[d].querySelectorAll('*');"
            + "for(var i=0;i<els.length;i++){if(els[i].children.length===0&&(els[i].textContent||'').toLowerCase().indexOf('hide wi-fi')>=0){label=els[i];break;}}}"
            + "if(label){var ly=label.getBoundingClientRect().top+label.getBoundingClientRect().height/2;var bestCb=null,bestDist=1e9;"
            + "for(var d2=0;d2<ds.length;d2++){var cbs=ds[d2].querySelectorAll('input[type=checkbox]');"
            + "for(var j=0;j<cbs.length;j++){var r=cbs[j].getBoundingClientRect();var dist=Math.abs((r.top+r.height/2)-ly);"
            + "if(dist<bestDist){bestDist=dist;bestCb=cbs[j];}}}"
            + "if(bestCb&&bestDist<60){if(bestCb.checked!==(action=='hide'))bestCb.click();"
            + "bestCb.checked=(action=='hide');fire(bestCb);done=clickText(['apply settings','apply','save']);}}"
            + "if(done){try{RawtaryBridge.onNavLog('علمت على الخانة ودست Apply');}catch(e){}}else{try{RawtaryBridge.onNavLog(label?'لقيت الاسم بس مش الخانة':'مش لاقي اسم الخانة');}catch(e){}}}"
            + "else if(action=='addmac'){var el=findInput(['mac'],'text')||findInput(['mac'],'');"
            + "if(el){el.value=value;fire(el);done=clickText(['add']);setTimeout(function(){clickText(['apply settings','apply','save']);},1500);}}"
            + "else if(action=='whitelist_off'||action=='whitelist_on'){var ds=docs();"
            + "for(var d=0;d<ds.length&&!done;d++){var sels=ds[d].querySelectorAll('select');"
            + "for(var i=0;i<sels.length;i++){for(var j=0;j<sels[i].options.length;j++){var tx=sels[i].options[j].text.toLowerCase();"
            + "if((action=='whitelist_off'&&tx.indexOf('disable')>=0)||(action=='whitelist_on'&&(tx.indexOf('allow')>=0&&tx.indexOf('only')>=0)))"
            + "{sels[i].selectedIndex=j;fire(sels[i]);done=clickText(['apply settings','apply','save']);break;}}}}"
            + "else if(action=='blockmac'){var ds=docs();for(var d=0;d<ds.length&&!done;d++){var trs=ds[d].querySelectorAll('tr');"
            + "for(var i=0;i<trs.length;i++){if(trs[i].innerText.toUpperCase().indexOf(value.toUpperCase())>=0){"
            + "var cb=trs[i].querySelector('input[type=checkbox]');if(cb){cb.checked=true;fire(cb);"
            + "done=clickText(['remove selected','remove']);setTimeout(function(){clickText(['apply settings','apply','save']);},1500);break;}}}}}"
            + "else if(action=='reboot'){done=clickText(['reboot','restart']);}"
            + "if(done){try{RawtaryBridge.onDirectDone(action);}catch(e){}}"
            + "})()";
        for (int delay : new int[]{2000, 5000, 8000, 11000, 14000, 17000, 20000, 24000, 28000, 32000, 36000, 40000, 45000, 50000, 55000}) {
            view.postDelayed(() -> { if (directAction != null) view.evaluateJavascript(js, null); }, delay);
        }
        view.postDelayed(() -> view.evaluateJavascript(js, null), 3500);
        view.postDelayed(() -> view.evaluateJavascript(js, null), 7000);
        view.postDelayed(() -> view.evaluateJavascript(js, null), 13000);
        view.postDelayed(() -> view.evaluateJavascript(js, null), 20000);
        view.postDelayed(() -> view.evaluateJavascript(js, null), 27000);
    }

    private void importRouterRows(String rows) {
        if (rows == null) return;
        java.util.regex.Pattern ipPat = java.util.regex.Pattern.compile("^\\d+\\.\\d+\\.\\d+\\.\\d+$");
        java.util.regex.Pattern macPat = java.util.regex.Pattern.compile("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$");
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        int imported = 0;
        for (String row : rows.split("\n")) {
            String ip = null, mac = null, host = null;
            for (String cell : row.split("\\|")) {
                String c = cell.trim();
                if (ipPat.matcher(c).matches()) ip = c;
                else if (macPat.matcher(c).matches()) mac = c.replace("-", ":").toUpperCase(Locale.US);
                else if (host == null && c.length() >= 3 && c.matches(".*[A-Za-z].*")
                        && !c.contains(":") && !c.matches("(?i)-?\\d+\\s*dBm")
                        && !c.matches("(?i)active clients|ip address|mac address|host name|interface|uptime|noise|rssi|wlan.*|eth.*|ipv4|ipv6|edit|add|remove"))
                    host = c;
            }
            if (mac != null && host != null) {
                prefs.edit().putString("name_" + mac, host).apply();
                if (ip != null) prefs.edit().putString("name_" + ip, host).apply();
                saveMacEntry(mac, host);
                imported++;
            }
        }
        final int count = imported;
        if (count > 0) {
            importMode = false;
            runOnUiThread(() -> {
                Toast.makeText(this, "تم استيراد " + count + " جهاز بأسمائهم من الراوتر ✓ اقفل الصفحة واعمل فحص", Toast.LENGTH_LONG).show();
                renderMacList();
            });
        }
    }

    private void importRouterDevices(String bodyText) {
        if (bodyText == null) return;
        String[] tokens = bodyText.split("\\s+");
        java.util.regex.Pattern ipPat = java.util.regex.Pattern.compile("^\\d+\\.\\d+\\.\\d+\\.\\d+$");
        java.util.regex.Pattern macPat = java.util.regex.Pattern.compile("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$");
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        int imported = 0;
        for (int i = 0; i < tokens.length; i++) {
            if (!macPat.matcher(tokens[i]).matches()) continue;
            String mac = tokens[i].replace("-", ":").toUpperCase(Locale.US);
            String ip = null, host = null;
            for (int j = Math.max(0, i - 14); j < Math.min(tokens.length, i + 15); j++) {
                String tok = tokens[j];
                if (ip == null && ipPat.matcher(tok).matches()) ip = tok;
                if (host == null && tok.length() >= 3 && tok.matches(".*[A-Za-z].*")
                        && !macPat.matcher(tok).matches() && !ipPat.matcher(tok).matches()
                        && !tok.matches("(?i)-?\\d+dBm") && !tok.contains(":")
                        && !tok.matches("(?i)active|clients|host|name|mac|address|interface|uptime|noise|rssi|wlan.*|eth.*|status|wi-fi|network|applications|system|information|logout|home|edit|add|remove|ipv4|ipv6|selected|apply|existing|filtering|only|allow|deny|disable|enable|save|settings"))
                    host = tok;
            }
            if (host != null) {
                prefs.edit().putString("name_" + mac, host).apply();
                if (ip != null) prefs.edit().putString("name_" + ip, host).apply();
                saveMacEntry(mac, host);
                imported++;
            }
        }
        final int count = imported;
        if (count > 0) {
            importMode = false;
            runOnUiThread(() -> {
                Toast.makeText(this, "تم استيراد " + count + " جهاز بأسمائهم من الراوتر ✓ اقفل الصفحة واعمل فحص", Toast.LENGTH_LONG).show();
                renderMacList();
            });
        }
    }

    private java.util.List<String[]> macEntries() {
        java.util.List<String[]> list = new ArrayList<>();
        Set<String> set = getSharedPreferences("router_manager", MODE_PRIVATE)
                .getStringSet("mac_entries", new HashSet<>());
        for (String e : set) {
            String[] parts = e.split("\\|", 2);
            list.add(new String[]{parts[0], parts.length > 1 ? parts[1] : ""});
        }
        Collections.sort(list, (a, b) -> a[0].compareTo(b[0]));
        return list;
    }

    private void saveMacEntry(String mac, String name) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        Set<String> set = new HashSet<>(prefs.getStringSet("mac_entries", new HashSet<>()));
        String existingName = "";
        for (String e : new ArrayList<>(set)) {
            if (e.startsWith(mac + "|")) {
                existingName = e.substring(mac.length() + 1);
                set.remove(e);
            }
        }
        set.add(mac + "|" + (name != null ? name : existingName));
        prefs.edit().putStringSet("mac_entries", set).apply();
    }

    private void removeMacEntry(String mac) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        Set<String> set = new HashSet<>(prefs.getStringSet("mac_entries", new HashSet<>()));
        set.removeIf(e -> e.startsWith(mac + "|"));
        prefs.edit().putStringSet("mac_entries", set).apply();
    }


    private void renderBlocked() {
        if (blockedBox == null) return;
        blockedBox.removeAllViews();
        String raw = getSharedPreferences("router_manager", MODE_PRIVATE).getString("blocked_entries", "");
        if (raw.isEmpty()) {
            blockedBox.addView(text("مفيش أجهزة محظورة. أي جهاز تحظره هيظهر هنا وتقدر ترجعه بزرار واحد.", 13, TEXT_ON_DARK_MUTED, false));
            return;
        }
        for (String entry : raw.split(";")) {
            String[] parts = entry.split("\\|", 2);
            final String mac = parts[0];
            final String name = parts.length > 1 ? parts[1] : "جهاز";
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(rounded(0xFF4A1620, 14));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(6), 0, 0);
            row.setLayoutParams(rlp);
            row.addView(text("🚫 " + name, 15, TEXT_ON_DARK, true));
            row.addView(text(mac, 12, TEXT_ON_DARK_MUTED, false));
            Button unblock = new Button(this);
            unblock.setText("إلغاء الحظر ورجوع الجهاز");
            unblock.setTextColor(Color.WHITE);
            unblock.setAllCaps(false);
            unblock.setBackground(rounded(TEAL, 12));
            unblock.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(44)));
            unblock.setOnClickListener(v -> {
                removeBlocked(mac);
                saveMacEntry(mac, name);
                renderBlocked();
                renderMacList();
                directRouterAction("addmac", mac,
                    "بنرجع الجهاز " + name + " للشبكة تاني.",
                    "WI-FI", "MAC Authentication");
            });
            row.addView(unblock);
            blockedBox.addView(row);
        }
    }

    private void addBlocked(String mac, String name) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        String raw = prefs.getString("blocked_entries", "");
        if (!raw.contains(mac)) {
            prefs.edit().putString("blocked_entries",
                raw.isEmpty() ? mac + "|" + name : raw + ";" + mac + "|" + name).apply();
        }
    }

    private void removeBlocked(String mac) {
        SharedPreferences prefs = getSharedPreferences("router_manager", MODE_PRIVATE);
        String raw = prefs.getString("blocked_entries", "");
        StringBuilder sb = new StringBuilder();
        for (String entry : raw.split(";")) {
            if (!entry.startsWith(mac)) {
                if (sb.length() > 0) sb.append(";");
                sb.append(entry);
            }
        }
        prefs.edit().putString("blocked_entries", sb.toString()).apply();
    }

    private void renderMacList() {
        if (macListBox == null) return;
        macListBox.removeAllViews();
        java.util.List<String[]> entries = macEntries();
        if (entries.isEmpty()) {
            macListBox.addView(text("لسه مفيش أجهزة محفوظة هنا. كل جهاز تضيفه من الخانة اللي فوق هيظهر في القائمة دي، والأجهزة اللي ضفتها قبل كده من صفحة الراوتر ضيفها هنا مرة واحدة عشان تظهر وتسميها.", 13, TEXT_ON_DARK_MUTED, false));
            return;
        }
        for (String[] entry : entries) {
            final String mac = entry[0];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            row.setBackground(rounded(NAVY, 14));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(6), 0, 0);
            row.setLayoutParams(rlp);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(entry[1].isEmpty() ? "جهاز بدون اسم" : entry[1], 15, TEXT_ON_DARK, true));
            texts.addView(text(mac, 12, TEXT_ON_DARK_MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout macBtns = new LinearLayout(this);
            macBtns.setOrientation(LinearLayout.HORIZONTAL);
            macBtns.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            Button rename = new Button(this);
            rename.setText("تسمية");
            rename.setTextColor(TEXT_ON_DARK);
            rename.setAllCaps(false);
            rename.setBackground(outlined(0xFF2A4A63, NAVY, 12));
            rename.setOnClickListener(v -> {
                EditText input = new EditText(this);
                input.setHint("اسم الجهاز، زي: موبايل أحمد");
                input.setText(entry[1]);
                new AlertDialog.Builder(this)
                    .setTitle("تسمية الجهاز")
                    .setView(input)
                    .setPositiveButton("حفظ", (d, w) -> {
                        saveMacEntry(mac, input.getText().toString().trim());
                        renderMacList();
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
            });
            rename.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
            macBtns.addView(rename);
            Button delete = new Button(this);
            delete.setText("حذف");
            delete.setTextColor(RED);
            delete.setAllCaps(false);
            delete.setBackground(outlined(RED, NAVY, 12));
            delete.setOnClickListener(v -> confirmThen(
                "حذف الجهاز ده؟",
                "هنشيله من قائمة التطبيق، وهنوصلك لصفحة الراوتر تشيله من قائمة المسموح لهم هناك كمان، فالجهاز مش هيعرف يدخل الشبكة تاني. ما تحذفش موبايلك انت.",
                () -> {
                    removeMacEntry(mac);
                    renderMacList();
                    openRouterPage(
                        "حذف الجهاز " + mac + ": هنوصلك لصفحة WI-FI > MAC Authentication. "
                        + "في جدول Existing MAC filtering علّم على خانة Remove جنب الـ MAC ده واضغط Remove Selected، وبعدين Apply settings بنفسك.",
                        "WI-FI", "MAC Authentication");
                }));
            delete.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
            macBtns.addView(delete);
            row.addView(macBtns);
            macListBox.addView(row);
        }
    }

    // ---------- التحديث التلقائي من GitHub Releases ----------
    private long updateDownloadId = -1;

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "1.0"; }
    }

    private int compareVersions(String a, String b) {
        String[] pa = a.replace("v", "").split("\\.");
        String[] pb = b.replace("v", "").split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? Integer.parseInt(pa[i].replaceAll("[^0-9]", "0")) : 0;
            int vb = i < pb.length ? Integer.parseInt(pb[i].replaceAll("[^0-9]", "0")) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private void checkForUpdate(boolean manual) {
        pool.execute(() -> {
            try {
                URL url = new URL("https://api.github.com/repos/bahaasaied/router-control/releases/latest");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                InputStream in = conn.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                JSONObject rel = new JSONObject(out.toString("UTF-8"));
                String tag = rel.optString("tag_name", "");
                String apkUrl = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name", "").endsWith(".apk"))
                        apkUrl = a.optString("browser_download_url", null);
                }
                final String latest = tag, link = apkUrl;
                runOnUiThread(() -> {
                    if (link != null && compareVersions(latest, appVersion()) > 0) {
                        new AlertDialog.Builder(this)
                            .setTitle("فيه تحديث جديد " + latest)
                            .setMessage("نسخة جديدة من التطبيق جاهزة. هننزلها ونثبتها فوق النسخة الحالية من غير ما تخسر أي إعدادات.")
                            .setPositiveButton("نزّل وثبّت", (d, w) -> downloadUpdate(link))
                            .setNegativeButton("بعدين", null)
                            .show();
                    } else if (manual) {
                        Toast.makeText(this, "انت على أحدث نسخة (" + appVersion() + ")", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                if (manual) runOnUiThread(() ->
                    Toast.makeText(this, "مش قادر أفحص التحديثات دلوقتي، اتأكد من النت", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void downloadUpdate(String apkUrl) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "اسمح للتطبيق بتثبيت التحديثات من الإعدادات اللي هتفتح، وبعدين ارجع دوس فحص التحديثات", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
        req.setTitle("تحديث إدارة الراوتر");
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setDestinationInExternalFilesDir(this, null, "router-update.apk");
        updateDownloadId = dm.enqueue(req);
        Toast.makeText(this, "بيتنزل التحديث...", Toast.LENGTH_SHORT).show();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != updateDownloadId) return;
                unregisterReceiver(this);
                Uri uri = dm.getUriForDownloadedFile(id);
                if (uri == null) return;
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(uri, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(install);
            }
        };
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED);
        else
            registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }
}
