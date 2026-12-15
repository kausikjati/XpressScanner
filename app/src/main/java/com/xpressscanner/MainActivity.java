package com.xpressscanner;

import static com.xpressscanner.ui.AppColors.*;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppQosSettings;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.activity.ComponentActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.xpressscanner.logic.HidKeyboardMapper;
import com.xpressscanner.logic.ScanHistoryRepository;
import com.xpressscanner.ui.ScannerLayout;
import com.xpressscanner.ui.ScannerUi;
import com.xpressscanner.viewmodel.ScannerViewModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RequiresApi(api = Build.VERSION_CODES.P)
public class MainActivity extends ComponentActivity {
    private static final int PERMISSION_REQUEST = 101;
    // Lower this value to send keys faster; raise it if the host misses characters.
    private static final int KEY_SEND_DELAY_MS = 10;
    private static final int KEY_SEND_SETTLE_DELAY_MS = 100;
    private static final int BULK_REPEAT_SEND_DELAY_MS = 1000;
    private static final byte[] EMPTY_HID_REPORT = new byte[8];
    private static final String CONNECTION_LOST_MESSAGE = "Connection stale. Reconnect from Windows Bluetooth.";

    private final ExecutorService hidExecutor = Executors.newSingleThreadExecutor();
    private ScannerCamera camera;

    // UI Elements
    private ScannerUi ui;
    private ScannerLayout screen;
    private TextView lastScanText;
    private EditText manualInput;
    private Button deviceButton;
    private Button connectButton;

    private BluetoothAdapter bluetoothAdapter;
    private final ArrayList<BluetoothDevice> pairedDevices = new ArrayList<>();
    private BluetoothDevice selectedDevice;

    // Framework State Trackers
    private BluetoothHidDevice hidDeviceProxy;
    private BluetoothDevice hidConnectedDevice;
    private boolean isAppRegistered = false;

    private ScannerViewModel viewModel;
    private ScanHistoryRepository historyRepository;

    private ToneGenerator toneGenerator;
    private SharedPreferences prefs;

    // Screen Wake
    private final Handler screenHandler = new Handler(Looper.getMainLooper());
    private final Runnable screenOffRunnable = () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences("XpressPrefs", MODE_PRIVATE);
        viewModel = new ViewModelProvider(this).get(ScannerViewModel.class);
        historyRepository = new ScanHistoryRepository(prefs);
        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);

        buildLayout();
        requestNeededPermissions();
        resetScreenTimeout();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (hasBluetoothPermission()) {
            restoreLastDevice();
            if (bluetoothAdapter != null && bluetoothAdapter.isEnabled()) {
                if (hidDeviceProxy == null) {
                    setupHidProfile();
                } else if (!isAppRegistered) {
                    registerHidApp();
                } else {
                    syncConnectionState();
                }
            }
        }
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        resetScreenTimeout();
    }

    private void resetScreenTimeout() {
        runOnUiThread(() -> {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            screenHandler.removeCallbacks(screenOffRunnable);
            screenHandler.postDelayed(screenOffRunnable, 15000);
        });
    }

    private void buildLayout() {
        ui = new ScannerUi(this);
        screen = new ScannerLayout(this, ui);
        screen.header.addView(ui.icon(R.drawable.ic_scan_logo, MINT), dp(32), dp(32));
        ui.gap(screen.header, 10);
        screen.title(R.string.app_name);
        Button offline = ui.button(R.string.offline, R.drawable.ic_offline_scan, VIOLET, VIOLET_SURFACE);
        offline.setOnClickListener(v -> startActivity(new android.content.Intent(this, OfflineScanActivity.class)));
        screen.header.addView(offline);
        buildConnectionPanel();

        camera = new ScannerCamera(this, screen.preview, screen.overlay, this::handleScan,
                () -> updateStatusUI("Camera init failed.", CORAL));
        camera.setAutoScan(viewModel.isAutoScanMode());
        screen.showMode(viewModel.isAutoScanMode());
        screen.mode.setOnClickListener(v -> {
            boolean autoScan = viewModel.toggleAutoScanMode();
            camera.setAutoScan(autoScan);
            screen.showMode(autoScan);
            toast(autoScan ? "Auto scan enabled" : "Tap and hold the camera to scan");
        });
        screen.flash.setOnClickListener(v -> {
            if (!camera.toggleTorch()) toast("Flash not supported.");
        });
        camera.observeTorch(screen::showFlash);

        LinearLayout latest = ui.row();
        latest.addView(ui.icon(R.drawable.ic_barcode, VIOLET), dp(28), dp(28));
        ui.gap(latest, 12);
        LinearLayout value = ui.column();
        value.addView(ui.caption(R.string.last_scan));
        lastScanText = ui.text(getString(R.string.no_scan), 16, TEXT, true);
        ui.oneLine(lastScanText);
        lastScanText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        value.addView(lastScanText, ui.line(3));
        latest.addView(value, ui.grow());
        ImageButton help = ui.iconButton(R.drawable.ic_info, R.string.help, MUTED, 0);
        help.setOnClickListener(v -> showInstructionsDialog());
        latest.addView(help, dp(48), dp(48));
        screen.below.addView(latest, ui.line(0));

        Button history = ui.button(R.string.history, R.drawable.ic_history, TEXT, RAISED);
        history.setOnClickListener(v -> showHistoryDialog());
        Button bulk = ui.button(R.string.bulk, R.drawable.ic_bulk, TEXT, RAISED);
        bulk.setOnClickListener(v -> showBulkSendDialog());
        screen.below.addView(ui.actions(history, bulk), ui.line(screen.spacing));

        LinearLayout manualPanel = ui.row();
        manualInput = ui.input(R.string.manual);
        manualInput.setSingleLine(true);
        manualInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        manualInput.setCompoundDrawablesRelative(ui.drawable(R.drawable.ic_keyboard, MUTED, 22), null, null, null);
        manualInput.setCompoundDrawablePadding(dp(10));
        manualInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendManualValue();
                return true;
            }
            return false;
        });

        ImageButton sendButton = ui.iconButton(R.drawable.ic_send, R.string.send, INK, MINT);
        sendButton.setBackground(ui.action(MINT, 17));
        ui.pad(sendButton, 15, 15);
        sendButton.setOnClickListener(v -> sendManualValue());

        // Disable by default and reduce alpha
        sendButton.setEnabled(false);
        sendButton.setAlpha(0.5f);

        // Listen to text changes to enable/disable the button
        manualInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                boolean hasText = s != null && s.toString().trim().length() > 0;
                sendButton.setEnabled(hasText);
                sendButton.setAlpha(hasText ? 1.0f : 0.5f);
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });

        manualPanel.addView(manualInput, ui.grow());
        ui.gap(manualPanel, 10);
        manualPanel.addView(sendButton, dp(54), dp(54));
        screen.below.addView(manualPanel, ui.line(screen.spacing));
        screen.install();
    }

    private void buildConnectionPanel() {
        LinearLayout panel = ui.card();
        ui.pad(panel, 10, screen.spacing / 2);
        LinearLayout devices = ui.row();
        deviceButton = ui.button(R.string.device, R.drawable.ic_bluetooth, TEXT, 0);
        deviceButton.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        ui.oneLine(deviceButton);
        ui.pad(deviceButton, 2, 6);
        deviceButton.setCompoundDrawablesRelative(ui.drawable(R.drawable.ic_bluetooth, VIOLET, 24),
                null, ui.drawable(R.drawable.ic_down, MUTED, 16), null);
        deviceButton.setOnClickListener(v -> {
            if (requestBluetoothPermissionIfNeeded()) loadPairedDevices();
        });
        devices.addView(deviceButton, ui.grow());
        ImageButton refresh = ui.iconButton(R.drawable.ic_refresh, R.string.refresh, MUTED, 0);
        refresh.setOnClickListener(v -> {
            if (requestBluetoothPermissionIfNeeded()) loadPairedDevices();
        });
        devices.addView(refresh, dp(48), dp(48));
        connectButton = ui.button(R.string.connect, 0, INK, MINT);
        connectButton.setOnClickListener(v -> {
            if (requestBluetoothPermissionIfNeeded()) toggleConnection();
        });
        panel.addView(devices);
        if (getResources().getConfiguration().fontScale > 1.15f) {
            panel.addView(connectButton, ui.line(4));
        } else {
            devices.addView(connectButton);
        }
        screen.showStatus(getString(R.string.disconnected), MUTED);
        ui.pad(screen.status, 8, 5);
        panel.addView(screen.status, ui.line(2));
        screen.above.addView(panel);
    }

    private void showBulkSendDialog() {
        ScannerUi.Sheet sheet = ui.new Sheet(R.string.bulk);
        EditText bulkInput = ui.input(R.string.bulk_hint);
        bulkInput.setGravity(Gravity.TOP | Gravity.START);
        bulkInput.setSingleLine(false);
        bulkInput.setMinLines(6);
        bulkInput.setMaxLines(10);
        sheet.body.addView(bulkInput, ui.line(0));
        Switch repeatSwitch = new Switch(this);
        repeatSwitch.setText(R.string.repeat);
        repeatSwitch.setTextColor(TEXT);
        repeatSwitch.setTextSize(15);
        repeatSwitch.setMinimumHeight(dp(52));
        sheet.body.addView(repeatSwitch, ui.line(8));
        Button stopBtn = ui.button(R.string.stop, R.drawable.ic_stop, CORAL, DANGER);
        Button sendBtn = ui.button(R.string.send_all, R.drawable.ic_send, INK, MINT);
        sheet.body.addView(ui.actions(stopBtn, sendBtn), ui.line(12));
        sheet.show();
        Dialog dialog = sheet.dialog;
        camera.setDialogOpen(true);

        final boolean[] isBulkSending = {false};

        stopBtn.setOnClickListener(v -> {
            isBulkSending[0] = false;
            toast("Bulk sending stopped.");
            resetScreenTimeout();
        });

        sendBtn.setOnClickListener(v -> {
            if (!hasActiveHidConnection()) {
                triggerErrorBeep();
                toast("Transmission failed: Not connected.");
                return;
            }
            if (isBulkSending[0]) {
                toast("Already sending...");
                return;
            }
            if (viewModel.isTyping() || viewModel.hasPendingScans()) {
                toast("Wait for queued scans to finish.");
                return;
            }
            isBulkSending[0] = true;
            toast("Starting bulk send...");

            runOnUiThread(() -> {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                screenHandler.removeCallbacks(screenOffRunnable);
            });

            hidExecutor.execute(() -> {
                while (isBulkSending[0]) {
                    String[] currentText = new String[1];
                    boolean[] shouldRepeatLine = new boolean[1];
                    runOnUiThread(() -> {
                        currentText[0] = bulkInput.getText().toString();
                        shouldRepeatLine[0] = repeatSwitch.isChecked();
                    });
                    try { Thread.sleep(50); } catch (InterruptedException e) {}

                    if (currentText[0] == null || currentText[0].trim().isEmpty()) {
                        isBulkSending[0] = false;
                        runOnUiThread(() -> {
                            toast("Finished bulk sending.");
                            resetScreenTimeout();
                        });
                        break;
                    }

                    String[] lines = currentText[0].split("\n");
                    String lineToSend = null;
                    int firstValidIndex = -1;
                    for (int i = 0; i < lines.length; i++) {
                        if (!lines[i].trim().isEmpty()) {
                            lineToSend = lines[i].trim();
                            firstValidIndex = i;
                            break;
                        }
                    }

                    if (lineToSend == null) {
                        isBulkSending[0] = false;
                        runOnUiThread(() -> {
                            toast("Finished bulk sending.");
                            resetScreenTimeout();
                        });
                        break;
                    }

                    if (!isBulkSending[0]) break;

                    viewModel.startTyping(lineToSend);
                    String finalLine = lineToSend;
                    int repeatCount = shouldRepeatLine[0] ? 2 : 1;

                    boolean transmissionSucceeded = false;
                    try {
                        for (int repeatIndex = 0; repeatIndex < repeatCount && isBulkSending[0]; repeatIndex++) {
                            triggerSuccessBeep();
                            int displayRepeatIndex = repeatIndex + 1;
                            runOnUiThread(() -> lastScanText.setText(repeatCount > 1
                                    ? "Bulk scan " + displayRepeatIndex + "/" + repeatCount + ": " + finalLine
                                    : "Bulk scan: " + finalLine));

                            for (int charIndex = 0; charIndex <= finalLine.length(); charIndex++) {
                                char c = charIndex == finalLine.length() ? '\n' : finalLine.charAt(charIndex);
                                byte[] report = HidKeyboardMapper.charToHidReport(c);
                                sendHidReportOrThrow(report);
                                Thread.sleep(KEY_SEND_DELAY_MS);
                                sendHidReportOrThrow(EMPTY_HID_REPORT);
                                Thread.sleep(KEY_SEND_DELAY_MS);
                            }
                            sleepQuietly(KEY_SEND_SETTLE_DELAY_MS);
                            if (repeatIndex < repeatCount - 1 && isBulkSending[0]) {
                                sleepQuietly(BULK_REPEAT_SEND_DELAY_MS);
                            }
                        }
                        transmissionSucceeded = true;
                    } catch (Exception e) {
                        handleHidSendFailure();
                        isBulkSending[0] = false;
                    } finally {
                        releaseAllHidKeysQuietly();
                    }
                    viewModel.finishTyping();

                    if (transmissionSucceeded) {
                        final int indexToRemove = firstValidIndex;
                        runOnUiThread(() -> {
                            StringBuilder newText = new StringBuilder();
                            for (int i = 0; i < lines.length; i++) {
                                if (i == indexToRemove) continue;
                                newText.append(lines[i]);
                                if (i < lines.length - 1) newText.append("\n");
                            }
                            bulkInput.setText(newText.toString());
                            bulkInput.setSelection(0);
                        });
                    }

                    try {
                        for(int i=0; i<30; i++) {
                            if(!isBulkSending[0]) break;
                            Thread.sleep(100);
                        }
                    } catch (InterruptedException e) {}
                }
                runOnUiThread(this::processQueue);
            });
        });

        dialog.setOnDismissListener(d -> {
            isBulkSending[0] = false;
            resetScreenTimeout();
            camera.setDialogOpen(false);
        });
    }

    // --- SCAN HISTORY SYSTEM ---
    private void showHistoryDialog() {
        List<ScanHistoryRepository.ScanHistoryItem> historyItems = historyRepository.getRecentHistory();

        ScannerUi.Sheet sheet = ui.new Sheet(R.string.scan_history);
        if (historyItems.isEmpty()) {
            sheet.body.addView(ui.empty(R.drawable.ic_history, R.string.empty_history));
        }
        for (ScanHistoryRepository.ScanHistoryItem item : historyItems) {
            sheet.body.addView(createHistoryItemView(item), ui.line(8));
        }
        Button clearAllBtn = null;
        if (!historyItems.isEmpty()) {
            clearAllBtn = ui.button(R.string.clear, R.drawable.ic_delete, CORAL, DANGER);
            sheet.body.addView(clearAllBtn, ui.line(16));
        }
        sheet.show();
        Dialog dialog = sheet.dialog;
        camera.setDialogOpen(true);
        dialog.setOnDismissListener(d -> camera.setDialogOpen(false));

        if (clearAllBtn != null) {
            clearAllBtn.setOnClickListener(v -> {
                historyRepository.clearHistory();
                toast("History cleared");
                dialog.dismiss();
            });
        }
    }

    private View createHistoryItemView(ScanHistoryRepository.ScanHistoryItem item) {
        LinearLayout itemCard = ui.card();
        itemCard.addView(ui.text(item.formattedTime, 13, MUTED, false));
        TextView value = ui.text(item.value, 16, TEXT, false);
        value.setTypeface(Typeface.MONOSPACE);
        itemCard.addView(value, ui.line(6));
        Button copyBtn = ui.button(R.string.copy, R.drawable.ic_copy, TEXT, RAISED);
        copyBtn.setOnClickListener(v -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            android.content.ClipData clip = android.content.ClipData.newPlainText("Barcode", item.value);
            clipboard.setPrimaryClip(clip);
            toast("Copied!");
        });

        Button sendBtn = ui.button(R.string.resend, R.drawable.ic_send, VIOLET, VIOLET_SURFACE);
        sendBtn.setOnClickListener(v -> enqueueScan(item.value));
        itemCard.addView(ui.actions(copyBtn, sendBtn), ui.line(12));
        return itemCard;
    }

    private void showInstructionsDialog() {
        ScannerUi.Sheet sheet = ui.new Sheet(R.string.help);
        sheet.body.addView(ui.text(getText(R.string.instructions), 16, TEXT, false));
        sheet.show();
    }

    private void updateStatusUI(String message, int color) {
        runOnUiThread(() -> screen.showStatus(message, color));
    }

    private void showConnectionAction(boolean connected) {
        ui.style(connectButton, connected ? R.string.disconnect : R.string.connect, 0,
                connected ? CORAL : INK, connected ? DANGER : MINT);
    }

    @SuppressLint("MissingPermission")
    private void restoreLastDevice() {
        String savedMac = prefs.getString("last_device_mac", null);
        if (savedMac != null && bluetoothAdapter != null) {
            Set<BluetoothDevice> bondedDevices = bluetoothAdapter.getBondedDevices();
            for (BluetoothDevice device : bondedDevices) {
                if (device.getAddress().equals(savedMac)) {
                    selectedDevice = device;
                    String name = device.getName() == null ? "Unknown Machine" : device.getName();
                    runOnUiThread(() -> deviceButton.setText(name));
                    break;
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void syncConnectionState() {
        if (hidDeviceProxy != null) {
            List<BluetoothDevice> connected = hidDeviceProxy.getConnectedDevices();
            if (!connected.isEmpty()) {
                if (hidConnectedDevice != null && !hidConnectedDevice.equals(connected.get(0))) {
                    viewModel.clearPendingScans();
                }
                hidConnectedDevice = connected.get(0);
                String name = hidConnectedDevice.getName() == null ? "Unknown Host" : hidConnectedDevice.getName();
                updateStatusUI("Connected to " + name, MINT);
                runOnUiThread(() -> showConnectionAction(true));
            } else {
                hidConnectedDevice = null;
                viewModel.clearPendingScans();
                if (isAppRegistered) {
                    updateStatusUI("Ready to connect", MUTED);
                }
                runOnUiThread(() -> showConnectionAction(false));
            }
        }
    }

    private void requestNeededPermissions() {
        ArrayList<String> permissions = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.CAMERA);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (permissions.isEmpty()) {
            setupHidProfile();
        } else {
            ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), PERMISSION_REQUEST);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                camera.startIfReady();
            } else {
                updateStatusUI("Camera denied. Scanning disabled.", CORAL);
            }
            if (hasBluetoothPermission()) {
                setupHidProfile();
            }
        }
    }

    private boolean requestBluetoothPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ArrayList<String> permissions = new ArrayList<>();
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (!permissions.isEmpty()) {
                ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), PERMISSION_REQUEST);
                return false;
            }
        }
        return true;
    }

    private void showBluetoothOffMessage() {
        updateStatusUI("Your Bluetooth is off. Turn it on to connect.", CORAL);
        runOnUiThread(() -> {
            deviceButton.setText(R.string.bluetooth_off);
            showConnectionAction(false);
        });
        toast("Your Bluetooth is off. Turn it on to connect.");
    }

    @SuppressLint("MissingPermission")
    private void setupHidProfile() {
        if (bluetoothAdapter == null) return;
        bluetoothAdapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDeviceProxy = (BluetoothHidDevice) proxy;
                    registerHidApp();
                }
            }
            @Override
            public void onServiceDisconnected(int profile) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDeviceProxy = null;
                    viewModel.clearPendingScans();
                }
            }
        }, BluetoothProfile.HID_DEVICE);
    }

    @SuppressLint("MissingPermission")
    private void registerHidApp() {
        BluetoothHidDeviceAppSdpSettings sdpSettings = new BluetoothHidDeviceAppSdpSettings(
                "Xpress Scanner",
                "Android Bluetooth Scanner",
                "Xpress",
                BluetoothHidDevice.SUBCLASS1_KEYBOARD,
                HidKeyboardMapper.HID_KEYBOARD_DESCRIPTOR
        );

        // FIX: Windows strictly requires explicit QoS parameters for HID endpoints.
        // These are standard USB-HID timing defaults to prevent Windows from dropping the connection.
        BluetoothHidDeviceAppQosSettings qosSettings = new BluetoothHidDeviceAppQosSettings(
                BluetoothHidDeviceAppQosSettings.SERVICE_GUARANTEED,
                800,   // Token rate
                9,     // Token bucket size
                0,     // Peak bandwidth
                11250, // Latency
                BluetoothHidDeviceAppQosSettings.MAX // Delay variation
        );

        // Inject qosSettings instead of passing null
        hidDeviceProxy.registerApp(sdpSettings, qosSettings, qosSettings, ContextCompat.getMainExecutor(this), new BluetoothHidDevice.Callback() {
            @Override
            public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
                isAppRegistered = registered;
                if (registered) {
                    syncConnectionState();
                } else {
                    updateStatusUI("Scanner unregistered.", CORAL);
                }
            }

            @Override
            public void onConnectionStateChanged(BluetoothDevice device, int state) {
                syncConnectionState();
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    triggerConnectBeep();
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    // Instantly reset UI if Windows abruptly drops the connection
                    runOnUiThread(() -> {
                        showConnectionAction(false);
                        updateStatusUI("Disconnected.", CORAL);
                    });
                }
            }
        });
    }

    @SuppressLint("MissingPermission")
    private void toggleConnection() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            showBluetoothOffMessage();
            return;
        }

        if (hidDeviceProxy == null) {
            toast("Framework restarting. Please wait...");
            setupHidProfile();
            return;
        }
        if (!isAppRegistered) {
            toast("Registering scanner. Please wait...");
            registerHidApp();
            return;
        }

        if (hidConnectedDevice != null) {
            updateStatusUI("Disconnecting...", MUTED);
            hidDeviceProxy.disconnect(hidConnectedDevice);
        } else {
            if (selectedDevice == null) {
                toast("Choose a paired device first.");
                return;
            }
            prefs.edit().putString("last_device_mac", selectedDevice.getAddress()).apply();

            updateStatusUI("Connecting…", MUTED);

            // FIX: Catch Windows immediate security rejections
            boolean connectInitiated = hidDeviceProxy.connect(selectedDevice);
            if (!connectInitiated) {
                updateStatusUI("Connection rejected.", CORAL);

                new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                        .setTitle("Windows Blocked Connection")
                        .setMessage("Windows is blocking the keyboard profile because it cached your phone as a standard device.\n\nTo fix this:\n1. Go to Windows Bluetooth Settings.\n2. Remove/Unpair your phone.\n3. KEEP THIS APP OPEN so the scanner is running.\n4. Pair your phone again from Windows.")
                        .setPositiveButton("Got it", null)
                        .show().getWindow().setBackgroundDrawable(ui.shape(PANEL, LINE, 24));
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void loadPairedDevices() {
        pairedDevices.clear();
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            showBluetoothOffMessage();
            return;
        }
        Set<BluetoothDevice> bondedDevices = bluetoothAdapter.getBondedDevices();
        pairedDevices.addAll(bondedDevices);

        ScannerUi.Sheet sheet = ui.new Sheet(R.string.devices);
        Dialog dialog = sheet.dialog;
        if (pairedDevices.isEmpty()) {
            sheet.body.addView(ui.empty(R.drawable.ic_bluetooth, R.string.no_devices));
        } else {
            for (BluetoothDevice device : pairedDevices) {
                String name = device.getName() == null ? "Unknown Machine" : device.getName();
                String mac = device.getAddress();

                LinearLayout itemCard = ui.row();
                itemCard.setBackground(ui.action(PANEL, 16));
                ui.pad(itemCard, 12, 14);
                itemCard.addView(ui.icon(R.drawable.ic_bluetooth, VIOLET), dp(26), dp(26));
                ui.gap(itemCard, 12);
                LinearLayout labels = ui.column();
                labels.addView(ui.text(name, 16, TEXT, true));
                labels.addView(ui.text(mac, 13, MUTED, false), ui.line(3));
                itemCard.addView(labels, ui.grow());
                itemCard.addView(ui.icon(R.drawable.ic_chevron, MUTED), dp(22), dp(22));
                itemCard.setOnClickListener(v -> {
                    selectedDevice = device;
                    prefs.edit().putString("last_device_mac", selectedDevice.getAddress()).apply();
                    deviceButton.setText(name);
                    dialog.dismiss();
                });

                sheet.body.addView(itemCard, ui.line(8));
            }
        }
        sheet.show();
    }

    private void handleScan(String value) {
        long now = SystemClock.elapsedRealtime();
        if (viewModel.isDuplicateScan(value, now)) return;
        if (!hasActiveHidConnection()) {
            if (viewModel.shouldReportScanWarning(now)) {
                triggerErrorBeep();
                toast("Transmission failed: Not connected.");
            }
            return;
        }
        if (!viewModel.queueCameraScan(value, now)) {
            if (viewModel.shouldReportScanWarning(now)) {
                triggerErrorBeep();
                toast("Scan queue full. Wait and scan again.");
            }
            return;
        }
        processQueue();
    }

    private void enqueueScan(String value) {
        if (!hasActiveHidConnection()) {
            triggerErrorBeep();
            toast("Transmission failed: Not connected.");
            return;
        }
        viewModel.enqueueScan(value);
        processQueue();
    }

    private void sendManualValue() {
        String value = manualInput.getText().toString().trim();
        if (value.isEmpty()) return;

        if (!hasActiveHidConnection()) {
            triggerErrorBeep();
            toast("Transmission failed: Not connected to a computer.");
            return;
        }

        viewModel.enqueueScan(value);
        manualInput.setText("");
        processQueue();
    }

    // Core Queue Processor - handles overlapping scans sequentially
    private synchronized void processQueue() {
        if (isDestroyed() || viewModel.isTyping() || !viewModel.hasPendingScans()) return;
        String nextValue = viewModel.pollScan();
        if (nextValue != null) {
            sendValueFromQueue(nextValue);
        }
    }

    private void sendValueFromQueue(String value) {
        if (!hasActiveHidConnection()) {
            triggerErrorBeep();
            runOnUiThread(() -> toast("Scan failed: Not connected to a computer."));
            viewModel.clearPendingScans();
            return;
        }

        viewModel.startTyping(value);
        triggerSuccessBeep();
        resetScreenTimeout();
        historyRepository.saveScan(value);
        runOnUiThread(() -> lastScanText.setText(value));

        hidExecutor.execute(() -> {
            try {
                for (int i = 0; i <= value.length(); i++) {
                    char c = i == value.length() ? '\n' : value.charAt(i);
                    byte[] report = HidKeyboardMapper.charToHidReport(c);
                    sendHidReportOrThrow(report);
                    Thread.sleep(KEY_SEND_DELAY_MS);
                    sendHidReportOrThrow(EMPTY_HID_REPORT);
                    Thread.sleep(KEY_SEND_DELAY_MS);
                }
            } catch (Exception ex) {
                handleHidSendFailure();
            } finally {
                // FORCE RELEASE ALL KEYS on completion/error to prevent infinite loop typing on windows
                releaseAllHidKeysQuietly();

                sleepQuietly(KEY_SEND_SETTLE_DELAY_MS);
                runOnUiThread(() -> {
                    viewModel.finishTyping();
                    processQueue();
                });
            }
        });
    }

    @SuppressLint("MissingPermission")
    private boolean hasActiveHidConnection() {
        if (hidDeviceProxy == null || hidConnectedDevice == null) return false;
        try {
            if (hidDeviceProxy.getConnectionState(hidConnectedDevice) == BluetoothProfile.STATE_CONNECTED) {
                return true;
            }
        } catch (RuntimeException ignored) {}
        handleHidSendFailure();
        return false;
    }

    @SuppressLint("MissingPermission")
    private void sendHidReportOrThrow(byte[] report) {
        if (!hasActiveHidConnection() || !hidDeviceProxy.sendReport(hidConnectedDevice, 0, report)) {
            throw new IllegalStateException("HID report was not accepted by the Bluetooth stack");
        }
    }

    @SuppressLint("MissingPermission")
    private void handleHidSendFailure() {
        BluetoothDevice staleDevice = hidConnectedDevice;
        hidConnectedDevice = null;
        runOnUiThread(() -> {
            viewModel.clearPendingScans();
            showConnectionAction(false);
            updateStatusUI(CONNECTION_LOST_MESSAGE, CORAL);
            toast("Bluetooth connection lost. Disconnect/reconnect Windows if needed.");
        });
        try {
            if (hidDeviceProxy != null && staleDevice != null) {
                hidDeviceProxy.disconnect(staleDevice);
            }
        } catch (RuntimeException ignored) {}
    }

    @SuppressLint("MissingPermission")
    private void releaseAllHidKeysQuietly() {
        try {
            if (hidDeviceProxy != null && hidConnectedDevice != null) {
                hidDeviceProxy.sendReport(hidConnectedDevice, 0, EMPTY_HID_REPORT);
            }
        } catch (RuntimeException ignored) {}
    }

    private void sleepQuietly(long millis) {
        try { Thread.sleep(millis); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    private void triggerSuccessBeep() {
        try { if (toneGenerator != null) toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150); } catch (Exception ignored) {}
    }

    private void triggerConnectBeep() {
        try { if (toneGenerator != null) toneGenerator.startTone(ToneGenerator.TONE_PROP_PROMPT, 200); } catch (Exception ignored) {}
    }

    private void triggerErrorBeep() {
        try { if (toneGenerator != null) toneGenerator.startTone(ToneGenerator.TONE_SUP_ERROR, 350); } catch (Exception ignored) {}
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private int dp(int value) {
        return ui.dp(value);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        viewModel.clearPendingScans();
        hidExecutor.shutdown();
        screenHandler.removeCallbacks(screenOffRunnable);
        if (toneGenerator != null) toneGenerator.release();
        if (hidDeviceProxy != null) bluetoothAdapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDeviceProxy);
    }
}
