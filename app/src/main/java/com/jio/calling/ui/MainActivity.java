package com.jio.calling.ui;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

import com.jio.calling.R;
import com.jio.calling.gateway.GatewayAuthManager;
import com.jio.calling.model.JioAccount;
import com.jio.calling.provisioning.JioAccountStorage;
import com.jio.calling.service.JioSipService;
import com.jio.calling.sip.JioRegistrationListener;
import com.jio.calling.sip.JioSipManager;
import com.jio.calling.telecom.JioTelecomManager;
import com.jio.calling.util.AppPreferences;

/**
 * Main dashboard & configuration hub for Jio Landline.
 * Provides controls for:
 * - Real-time SIP registration & line status
 * - Stock dialer call interception toggle
 * - Android Telecom Calling Accounts integration & configuration
 * - Remote companion gateway pairing PIN & status
 * - Device and network diagnostics
 */
public class MainActivity extends AppCompatActivity implements JioRegistrationListener {
    private static final String TAG = "MainActivity";

    // Header Status Pill
    private LinearLayout llStatusPill;
    private ImageView ivStatusDot;
    private TextView tvStatusPill;

    // Quick Dialer & Call Log
    private EditText etDialNumber;
    private Button btnDialBackspace;
    private Button btnDialCall;
    private Button btnRefreshCallLog;
    private TextView tvCallLogEmpty;
    private LinearLayout llCallLogContainer;

    // Contacts
    private EditText etContactSearch;
    private Button btnRefreshContacts;
    private TextView tvContactsEmpty;
    private ListView lvContacts;
    private final List<ContactEntry> allContacts = new ArrayList<>();
    private final List<ContactEntry> filteredContacts = new ArrayList<>();
    private ContactsAdapter contactsAdapter;

    // Tabs & Bottom Navigation
    private View tabDialer;
    private View tabContacts;
    private View tabSettings;
    private View navDialer;
    private View navContacts;
    private View navSettings;
    private TextView tvNavDialer;
    private TextView tvNavContacts;
    private TextView tvNavSettings;

    // Line Status
    private TextView tvPhoneNumber;
    private Button btnRefresh;
    private TextView tvRouterHost;
    private TextView tvSipPort;
    private TextView tvRealmInfo;
    private TextView tvWifiSsid;
    private TextView tvStatusDesc;

    // Call Interception & Routing
    private SwitchCompat switchIntercept;
    private TextView tvInterceptStatus;

    // Android Telecom
    private LinearLayout cardTelecomSection;
    private SwitchCompat switchTelecom;
    private SwitchCompat switchTelecomUi;
    private SwitchCompat switchForceCallingAccount;
    private Button btnOpenTelecomSettings;
    private Button btnCopyAdbTelecom;
    private TextView tvTelecomStatus;
    private TextView tvForceAccountStatus;

    // Companion Gateway
    private TextView tvGatewayInfo;
    private TextView tvGatewayPin;
    private Button btnNewPin;
    private Button btnCopyPin;

    // Diagnostics
    private TextView tvDiagIp;
    private TextView tvDiagCodec;
    private TextView tvDiagMac;
    private TextView tvDiagEngine;
    private TextView tvDiagAndroid;
    private TextView tvDiagKeepalive;

    private JioSipManager sipManager;
    private GatewayAuthManager authManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Turn screen on and display smoothly on dedicated landline phone
        getWindow().addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                        android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD |
                        android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        setContentView(R.layout.activity_main);

        initViews();
        setupManagers();
        setupListeners();

        checkAndRequestPermissions();

        // Start background 24/7 service
        Intent serviceIntent = new Intent(this, JioSipService.class);
        serviceIntent.setAction(JioSipService.ACTION_START);
        ContextCompat.startForegroundService(this, serviceIntent);

        updateAccountDisplay();
        switchTab(0);
        handleDialIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDialIntent(intent);
    }

    private void handleDialIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_DIAL.equals(action) || Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data != null && "tel".equalsIgnoreCase(data.getScheme())) {
                String number = data.getSchemeSpecificPart();
                if (number != null && !number.trim().isEmpty()) {
                    etDialNumber.setText(number.trim());
                    etDialNumber.setSelection(etDialNumber.getText().length());
                }
            }
            switchTab(0);
        }
    }

    private static final int REQUEST_PERMISSIONS_CODE = 101;

    private void checkAndRequestPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            List<String> permissions = new ArrayList<>();
            permissions.add(Manifest.permission.RECORD_AUDIO);
            permissions.add(Manifest.permission.READ_PHONE_STATE);
            permissions.add(Manifest.permission.CALL_PHONE);
            permissions.add(Manifest.permission.READ_CALL_LOG);
            permissions.add(Manifest.permission.WRITE_CALL_LOG);
            permissions.add(Manifest.permission.READ_CONTACTS);

            if (Build.VERSION.SDK_INT >= 33) {
                permissions.add("android.permission.POST_NOTIFICATIONS");
            }
            if (Build.VERSION.SDK_INT >= 30) {
                permissions.add("android.permission.READ_PHONE_NUMBERS");
            }
            if (Build.VERSION.SDK_INT <= 28) {
                permissions.add(Manifest.permission.PROCESS_OUTGOING_CALLS);
            }

            List<String> permissionsToRequest = new ArrayList<>();
            for (String perm : permissions) {
                if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                    permissionsToRequest.add(perm);
                }
            }

            if (!permissionsToRequest.isEmpty()) {
                ActivityCompat.requestPermissions(
                        this,
                        permissionsToRequest.toArray(new String[0]),
                        REQUEST_PERMISSIONS_CODE);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS_CODE) {
            Log.i(TAG, "Permissions updated by user.");
            if (JioTelecomManager.isSupported() && AppPreferences.isTelecomEnabled(this)) {
                JioTelecomManager.registerPhoneAccount(this);
                updateTelecomStatusText();
            }
            loadCallLog();
            loadContacts();
        }
    }

    private void initViews() {
        llStatusPill = findViewById(R.id.ll_status_pill);
        ivStatusDot = findViewById(R.id.iv_status_dot);
        tvStatusPill = findViewById(R.id.tv_status_pill);

        etDialNumber = findViewById(R.id.et_dial_number);
        btnDialBackspace = findViewById(R.id.btn_dial_backspace);
        btnDialCall = findViewById(R.id.btn_dial_call);
        btnRefreshCallLog = findViewById(R.id.btn_refresh_call_log);
        tvCallLogEmpty = findViewById(R.id.tv_call_log_empty);
        llCallLogContainer = findViewById(R.id.ll_call_log_container);

        etContactSearch = findViewById(R.id.et_contact_search);
        btnRefreshContacts = findViewById(R.id.btn_refresh_contacts);
        tvContactsEmpty = findViewById(R.id.tv_contacts_empty);
        lvContacts = findViewById(R.id.lv_contacts);
        contactsAdapter = new ContactsAdapter();
        lvContacts.setAdapter(contactsAdapter);

        tabDialer = findViewById(R.id.tab_dialer);
        tabContacts = findViewById(R.id.tab_contacts);
        tabSettings = findViewById(R.id.tab_settings);
        navDialer = findViewById(R.id.nav_dialer);
        navContacts = findViewById(R.id.nav_contacts);
        navSettings = findViewById(R.id.nav_settings);
        tvNavDialer = findViewById(R.id.tv_nav_dialer);
        tvNavContacts = findViewById(R.id.tv_nav_contacts);
        tvNavSettings = findViewById(R.id.tv_nav_settings);

        tvPhoneNumber = findViewById(R.id.tv_phone_number);
        btnRefresh = findViewById(R.id.btn_refresh);
        tvRouterHost = findViewById(R.id.tv_router_host);
        tvSipPort = findViewById(R.id.tv_sip_port);
        tvRealmInfo = findViewById(R.id.tv_realm_info);
        tvWifiSsid = findViewById(R.id.tv_wifi_ssid);
        tvStatusDesc = findViewById(R.id.tv_status_desc);

        switchIntercept = findViewById(R.id.switch_intercept);
        tvInterceptStatus = findViewById(R.id.tv_intercept_status);

        cardTelecomSection = findViewById(R.id.card_telecom_section);
        switchTelecom = findViewById(R.id.switch_telecom);
        switchTelecomUi = findViewById(R.id.switch_telecom_ui);
        switchForceCallingAccount = findViewById(R.id.switch_force_calling_account);
        btnOpenTelecomSettings = findViewById(R.id.btn_open_telecom_settings);
        btnCopyAdbTelecom = findViewById(R.id.btn_copy_adb_telecom);
        tvTelecomStatus = findViewById(R.id.tv_telecom_status);
        tvForceAccountStatus = findViewById(R.id.tv_force_account_status);

        tvGatewayInfo = findViewById(R.id.tv_gateway_info);
        tvGatewayPin = findViewById(R.id.tv_gateway_pin);
        btnNewPin = findViewById(R.id.btn_new_pin);
        btnCopyPin = findViewById(R.id.btn_copy_pin);

        tvDiagIp = findViewById(R.id.tv_diag_ip);
        tvDiagCodec = findViewById(R.id.tv_diag_codec);
        tvDiagMac = findViewById(R.id.tv_diag_mac);
        tvDiagEngine = findViewById(R.id.tv_diag_engine);
        tvDiagAndroid = findViewById(R.id.tv_diag_android);
        tvDiagKeepalive = findViewById(R.id.tv_diag_keepalive);
    }

    private void setupManagers() {
        sipManager = JioSipManager.getInstance(this);
        sipManager.addRegistrationListener(this);
        authManager = GatewayAuthManager.getInstance(this);
    }

    private void setupListeners() {
        setupNavigationListeners();
        setupDialerListeners();
        setupContactsListeners();

        // --- 1. Stock Dialer Interception (Enabled by default on < Android 6, disabled
        // on Android 6+) ---
        boolean isInterceptEnabled = AppPreferences.isCallInterceptionEnabled(this);
        switchIntercept.setChecked(isInterceptEnabled);
        updateInterceptStatusText(isInterceptEnabled);

        switchIntercept.setOnCheckedChangeListener((buttonView, isChecked) -> {
            AppPreferences.setCallInterceptionEnabled(this, isChecked);
            updateInterceptStatusText(isChecked);
            String msg = isChecked
                    ? "Stock dialer call interception enabled"
                    : "Stock dialer call interception disabled";
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        });

        // --- 2. Android Telecom Integration ---
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // Android < 6.0: Hide the entire section of Android Telecom integration
            cardTelecomSection.setVisibility(View.GONE);
        } else {
            // Android 6.0+: Keep Android Telecom section visible
            cardTelecomSection.setVisibility(View.VISIBLE);

            boolean isTelecomEnabled = AppPreferences.isTelecomEnabled(this);
            switchTelecom.setChecked(isTelecomEnabled);

            boolean isTelecomUi = AppPreferences.isUseTelecomUiEnabled(this);
            switchTelecomUi.setChecked(isTelecomUi);
            switchTelecomUi.setEnabled(isTelecomEnabled);

            switchTelecom.setOnCheckedChangeListener((buttonView, isChecked) -> {
                AppPreferences.setTelecomEnabled(this, isChecked);
                switchTelecomUi.setEnabled(isChecked);
                if (isChecked) {
                    JioTelecomManager.registerPhoneAccount(this);
                    Toast.makeText(this, "Registered with Android Telecom", Toast.LENGTH_SHORT).show();
                } else {
                    JioTelecomManager.unregisterPhoneAccount(this);
                    Toast.makeText(this, "Unregistered from Android Telecom", Toast.LENGTH_SHORT).show();
                }
                updateTelecomStatusText();
            });

            switchTelecomUi.setOnCheckedChangeListener((buttonView, isChecked) -> {
                AppPreferences.setUseTelecomUiEnabled(this, isChecked);
                String msg = isChecked
                        ? "Using Android System In-Call UI"
                        : "Using App Custom Call Screen";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            });

            btnOpenTelecomSettings.setOnClickListener(v -> {
                boolean opened = JioTelecomManager.openCallingAccountsSettings(this);
                if (!opened) {
                    Toast.makeText(this, "Could not open Calling Accounts settings directly", Toast.LENGTH_SHORT)
                            .show();
                }
            });

            updateTelecomStatusText();
            setupForceCallingAccountControl();
        }

        // --- 3. Refresh Credentials / Router Sync ---
        btnRefresh.setOnClickListener(v -> {
            Toast.makeText(this, "Re-discovering router & credentials...", Toast.LENGTH_SHORT).show();
            JioAccountStorage.clear(this);
            Intent refreshIntent = new Intent(this, JioSipService.class);
            refreshIntent.setAction(JioSipService.ACTION_START);
            ContextCompat.startForegroundService(this, refreshIntent);
        });

        // --- 4. Companion PIN Management ---
        btnNewPin.setOnClickListener(v -> {
            String newPin = authManager.regeneratePin();
            tvGatewayPin.setText("PIN: " + newPin);
            Toast.makeText(this, "New PIN: " + newPin, Toast.LENGTH_SHORT).show();
        });

        btnCopyPin.setOnClickListener(v -> {
            String pin = authManager.getPin();
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                ClipData clip = ClipData.newPlainText("Companion PIN", pin);
                cm.setPrimaryClip(clip);
                Toast.makeText(this, "PIN copied to clipboard", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setupDialerListeners() {
        int[] keyIds = {
                R.id.btn_key_0, R.id.btn_key_1, R.id.btn_key_2,
                R.id.btn_key_3, R.id.btn_key_4, R.id.btn_key_5,
                R.id.btn_key_6, R.id.btn_key_7, R.id.btn_key_8,
                R.id.btn_key_9, R.id.btn_key_star, R.id.btn_key_hash
        };
        String[] keyChars = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#"};

        for (int i = 0; i < keyIds.length; i++) {
            final String ch = keyChars[i];
            View keyView = findViewById(keyIds[i]);
            if (keyView != null) {
                keyView.setOnClickListener(v -> etDialNumber.append(ch));
            }
        }

        // Long-press 0 for '+'
        View key0 = findViewById(R.id.btn_key_0);
        if (key0 != null) {
            key0.setOnLongClickListener(v -> {
                etDialNumber.append("+");
                return true;
            });
        }

        btnDialBackspace.setOnClickListener(v -> {
            int len = etDialNumber.getText().length();
            if (len > 0) {
                etDialNumber.getText().delete(len - 1, len);
            }
        });

        btnDialBackspace.setOnLongClickListener(v -> {
            etDialNumber.setText("");
            return true;
        });

        btnDialCall.setOnClickListener(v -> {
            String number = etDialNumber.getText().toString().trim();
            placeLandlineCall(number);
        });

        btnRefreshCallLog.setOnClickListener(v -> loadCallLog());
    }

    private void setupForceCallingAccountControl() {
        final String adbCommands =
                "adb shell telecom set-phone-account-enabled com.jio.calling/com.jio.calling.telecom.JioConnectionService jio_landline_voip 0\n" +
                "adb shell telecom set-user-selected-outgoing-phone-account com.jio.calling/com.jio.calling.telecom.JioConnectionService jio_landline_voip 0";

        boolean currentlyEnabled = JioTelecomManager.isPhoneAccountEnabled(this);
        switchForceCallingAccount.setOnCheckedChangeListener(null);
        switchForceCallingAccount.setChecked(currentlyEnabled);
        updateForceAccountUi(currentlyEnabled, false);

        btnCopyAdbTelecom.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("ADB Calling Account Commands", adbCommands));
                Toast.makeText(this, "ADB commands copied to clipboard", Toast.LENGTH_SHORT).show();
            }
        });

        switchForceCallingAccount.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                JioTelecomManager.registerPhoneAccount(this);
                tvForceAccountStatus.setText("Applying via root (su)...");
                tvForceAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                new Thread(() -> {
                    boolean rootOk = runRootCommand(
                            "telecom set-phone-account-enabled com.jio.calling/com.jio.calling.telecom.JioConnectionService jio_landline_voip 0 && " +
                            "telecom set-user-selected-outgoing-phone-account com.jio.calling/com.jio.calling.telecom.JioConnectionService jio_landline_voip 0");
                    runOnUiThread(() -> {
                        boolean enabled = JioTelecomManager.isPhoneAccountEnabled(this);
                        updateForceAccountUi(enabled, !rootOk && !enabled);
                        updateTelecomStatusText();
                        if (enabled) {
                            Toast.makeText(this, "Calling Account enabled & set as default", Toast.LENGTH_SHORT).show();
                        } else {
                            switchForceCallingAccount.setOnCheckedChangeListener(null);
                            switchForceCallingAccount.setChecked(false);
                            setupForceCallingAccountControl();
                            updateForceAccountUi(false, true);
                            Toast.makeText(this, "Root unavailable — use Copy ADB Command", Toast.LENGTH_SHORT).show();
                        }
                    });
                }).start();
            } else {
                new Thread(() -> {
                    runRootCommand("telecom set-phone-account-disabled com.jio.calling/com.jio.calling.telecom.JioConnectionService jio_landline_voip 0");
                    runOnUiThread(() -> {
                        boolean enabled = JioTelecomManager.isPhoneAccountEnabled(this);
                        updateForceAccountUi(enabled, false);
                        updateTelecomStatusText();
                    });
                }).start();
            }
        });
    }

    private void updateForceAccountUi(boolean enabled, boolean showAdbFallback) {
        if (enabled) {
            tvForceAccountStatus.setText("Active: Calling Account enabled in Android Telecom");
            tvForceAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.call_green));
            btnCopyAdbTelecom.setVisibility(View.GONE);
        } else if (showAdbFallback) {
            tvForceAccountStatus.setText("OxygenOS blocks non-root apps. Copy & run the ADB commands on PC:");
            tvForceAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.status_amber));
            btnCopyAdbTelecom.setVisibility(View.VISIBLE);
        } else {
            tvForceAccountStatus.setText("Enables Jio Calling Account & sets as default outgoing (via root or ADB)");
            tvForceAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            btnCopyAdbTelecom.setVisibility(View.VISIBLE);
        }
    }

    private boolean runRootCommand(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            int code = p.waitFor();
            return code == 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    private void setupNavigationListeners() {
        navDialer.setOnClickListener(v -> switchTab(0));
        navContacts.setOnClickListener(v -> switchTab(1));
        navSettings.setOnClickListener(v -> switchTab(2));
    }

    private void switchTab(int index) {
        tabDialer.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        tabContacts.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        tabSettings.setVisibility(index == 2 ? View.VISIBLE : View.GONE);

        int activeColor = ContextCompat.getColor(this, R.color.accent_blue_light);
        int inactiveColor = ContextCompat.getColor(this, R.color.text_secondary);

        tvNavDialer.setTextColor(index == 0 ? activeColor : inactiveColor);
        tvNavContacts.setTextColor(index == 1 ? activeColor : inactiveColor);
        tvNavSettings.setTextColor(index == 2 ? activeColor : inactiveColor);

        if (index == 0) {
            loadCallLog();
        } else if (index == 1 && allContacts.isEmpty()) {
            loadContacts();
        }
    }

    private void placeLandlineCall(String number) {
        if (number == null || number.trim().isEmpty()) {
            Toast.makeText(this, "Enter a phone number", Toast.LENGTH_SHORT).show();
            return;
        }
        String cleanNumber = number.trim();
        if (!sipManager.isRegistered()) {
            Toast.makeText(this, "SIP line is not registered yet", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            checkAndRequestPermissions();
            Toast.makeText(this, "Please grant Microphone permission", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent callIntent = new Intent(this, JioSipService.class);
        callIntent.setAction(JioSipService.ACTION_MAKE_CALL);
        callIntent.putExtra(JioSipService.EXTRA_PHONE_NUMBER, cleanNumber);
        ContextCompat.startForegroundService(this, callIntent);

        // Keep Jio Landline in the foreground during the call so Android allows RECORD_AUDIO
        Intent inCall = new Intent(this, InCallActivity.class);
        inCall.putExtra(InCallActivity.EXTRA_NUMBER, cleanNumber);
        startActivity(inCall);
    }

    private void setupContactsListeners() {
        btnRefreshContacts.setOnClickListener(v -> loadContacts());
        etContactSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterContacts(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        lvContacts.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filteredContacts.size()) {
                ContactEntry entry = filteredContacts.get(position);
                etDialNumber.setText(entry.number);
                etDialNumber.setSelection(entry.number.length());
                switchTab(0);
            }
        });
    }

    private void loadCallLog() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            tvCallLogEmpty.setText("Grant Call Log permission to view recent calls");
            tvCallLogEmpty.setVisibility(View.VISIBLE);
            llCallLogContainer.removeAllViews();
            return;
        }

        new Thread(() -> {
            List<CallLogEntry> entries = new ArrayList<>();
            Cursor cursor = null;
            try {
                String[] projection = {
                        CallLog.Calls.NUMBER,
                        CallLog.Calls.CACHED_NAME,
                        CallLog.Calls.TYPE,
                        CallLog.Calls.DATE,
                        CallLog.Calls.DURATION
                };
                cursor = getContentResolver().query(
                        CallLog.Calls.CONTENT_URI,
                        projection,
                        null,
                        null,
                        CallLog.Calls.DATE + " DESC"
                );
                if (cursor != null) {
                    int idxNum = cursor.getColumnIndex(CallLog.Calls.NUMBER);
                    int idxName = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME);
                    int idxType = cursor.getColumnIndex(CallLog.Calls.TYPE);
                    int idxDate = cursor.getColumnIndex(CallLog.Calls.DATE);
                    int idxDur = cursor.getColumnIndex(CallLog.Calls.DURATION);

                    while (cursor.moveToNext() && entries.size() < 25) {
                        String num = idxNum >= 0 ? cursor.getString(idxNum) : "";
                        String name = idxName >= 0 ? cursor.getString(idxName) : "";
                        int type = idxType >= 0 ? cursor.getInt(idxType) : CallLog.Calls.OUTGOING_TYPE;
                        long date = idxDate >= 0 ? cursor.getLong(idxDate) : 0L;
                        long dur = idxDur >= 0 ? cursor.getLong(idxDur) : 0L;
                        if (num != null && !num.isEmpty()) {
                            entries.add(new CallLogEntry(num, name, type, date, dur));
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error loading call log: " + e.getMessage());
            } finally {
                if (cursor != null) cursor.close();
            }

            runOnUiThread(() -> renderCallLog(entries));
        }).start();
    }

    private void renderCallLog(List<CallLogEntry> entries) {
        llCallLogContainer.removeAllViews();
        if (entries.isEmpty()) {
            tvCallLogEmpty.setText("No recent calls found");
            tvCallLogEmpty.setVisibility(View.VISIBLE);
            return;
        }
        tvCallLogEmpty.setVisibility(View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < entries.size(); i++) {
            final CallLogEntry entry = entries.get(i);
            View row = inflater.inflate(R.layout.item_call_or_contact, llCallLogContainer, false);
            TextView tvTitle = row.findViewById(R.id.tv_row_title);
            TextView tvSub = row.findViewById(R.id.tv_row_subtitle);
            TextView tvMeta = row.findViewById(R.id.tv_row_meta);
            Button btnCall = row.findViewById(R.id.btn_row_call);

            String title = (entry.name != null && !entry.name.isEmpty()) ? entry.name : entry.number;
            String typeLabel;
            if (entry.type == CallLog.Calls.INCOMING_TYPE) {
                typeLabel = "Incoming";
            } else if (entry.type == CallLog.Calls.MISSED_TYPE) {
                typeLabel = "Missed";
            } else {
                typeLabel = "Outgoing";
            }
            String sub = (entry.name != null && !entry.name.isEmpty())
                    ? (entry.number + " • " + typeLabel)
                    : typeLabel;
            CharSequence relTime = entry.date > 0
                    ? DateUtils.getRelativeTimeSpanString(entry.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    : "";

            tvTitle.setText(title);
            tvSub.setText(sub);
            tvMeta.setText(relTime);

            row.setOnClickListener(v -> {
                etDialNumber.setText(entry.number);
                etDialNumber.setSelection(entry.number.length());
            });
            btnCall.setOnClickListener(v -> placeLandlineCall(entry.number));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                lp.topMargin = (int) (6 * getResources().getDisplayMetrics().density);
            }
            llCallLogContainer.addView(row, lp);
        }
    }

    private void loadContacts() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            tvContactsEmpty.setText("Grant Contacts permission to view contacts");
            tvContactsEmpty.setVisibility(View.VISIBLE);
            allContacts.clear();
            filteredContacts.clear();
            contactsAdapter.notifyDataSetChanged();
            return;
        }

        new Thread(() -> {
            List<ContactEntry> loaded = new ArrayList<>();
            Cursor cursor = null;
            try {
                String[] projection = {
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                };
                cursor = getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        projection,
                        null,
                        null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
                );
                if (cursor != null) {
                    int idxName = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                    int idxNum = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                    String lastKey = "";
                    while (cursor.moveToNext()) {
                        String name = idxName >= 0 ? cursor.getString(idxName) : "";
                        String num = idxNum >= 0 ? cursor.getString(idxNum) : "";
                        if (num != null && !num.trim().isEmpty()) {
                            String cleanNum = num.replaceAll("\\s+", "");
                            String key = (name != null ? name : "") + "|" + cleanNum;
                            if (!key.equals(lastKey)) {
                                loaded.add(new ContactEntry(name != null ? name : cleanNum, cleanNum));
                                lastKey = key;
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error loading contacts: " + e.getMessage());
            } finally {
                if (cursor != null) cursor.close();
            }

            runOnUiThread(() -> {
                allContacts.clear();
                allContacts.addAll(loaded);
                String q = etContactSearch.getText() != null ? etContactSearch.getText().toString() : "";
                filterContacts(q);
            });
        }).start();
    }

    private void filterContacts(String query) {
        String q = query.trim().toLowerCase();
        filteredContacts.clear();
        for (ContactEntry c : allContacts) {
            if (q.isEmpty() || c.name.toLowerCase().contains(q) || c.number.toLowerCase().contains(q)) {
                filteredContacts.add(c);
            }
        }
        if (filteredContacts.isEmpty()) {
            tvContactsEmpty.setText(allContacts.isEmpty() ? "No contacts found" : "No matching contacts");
            tvContactsEmpty.setVisibility(View.VISIBLE);
        } else {
            tvContactsEmpty.setVisibility(View.GONE);
        }
        contactsAdapter.notifyDataSetChanged();
    }

    private static class CallLogEntry {
        final String number;
        final String name;
        final int type;
        final long date;
        final long duration;

        CallLogEntry(String number, String name, int type, long date, long duration) {
            this.number = number;
            this.name = name;
            this.type = type;
            this.date = date;
            this.duration = duration;
        }
    }

    private static class ContactEntry {
        final String name;
        final String number;

        ContactEntry(String name, String number) {
            this.name = name;
            this.number = number;
        }
    }

    private class ContactsAdapter extends BaseAdapter {
        @Override public int getCount() { return filteredContacts.size(); }
        @Override public Object getItem(int position) { return filteredContacts.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_call_or_contact, parent, false);
            }
            final ContactEntry entry = filteredContacts.get(position);
            TextView tvTitle = row.findViewById(R.id.tv_row_title);
            TextView tvSub = row.findViewById(R.id.tv_row_subtitle);
            TextView tvMeta = row.findViewById(R.id.tv_row_meta);
            Button btnCall = row.findViewById(R.id.btn_row_call);

            tvTitle.setText(entry.name);
            tvSub.setText(entry.number);
            tvMeta.setText("");
            btnCall.setOnClickListener(v -> placeLandlineCall(entry.number));
            return row;
        }
    }

    private void updateInterceptStatusText(boolean isEnabled) {
        if (isEnabled) {
            tvInterceptStatus.setText("Active: Calls placed in phone dialer will route via Jio Landline");
            tvInterceptStatus.setTextColor(getResources().getColor(R.color.call_green));
        } else {
            tvInterceptStatus.setText("Disabled: Outgoing calls will proceed normally through cellular SIM");
            tvInterceptStatus.setTextColor(getResources().getColor(R.color.status_amber));
        }
    }

    private void updateTelecomStatusText() {
        if (!JioTelecomManager.isSupported())
            return;

        boolean isRegistered = JioTelecomManager.isPhoneAccountRegistered(this);
        boolean isEnabled = JioTelecomManager.isPhoneAccountEnabled(this);

        if (isEnabled) {
            tvTelecomStatus.setText("Status: Calling Account Active in Android Settings");
            tvTelecomStatus.setTextColor(getResources().getColor(R.color.call_green));
        } else if (isRegistered) {
            tvTelecomStatus.setText("Status: Registered. (Tap button to enable in Settings)");
            tvTelecomStatus.setTextColor(getResources().getColor(R.color.status_amber));
        } else {
            tvTelecomStatus.setText("Status: Not Registered with TelecomManager");
            tvTelecomStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    private void updateAccountDisplay() {
        JioAccount account = JioAccountStorage.load(this);
        boolean isReg = sipManager != null && sipManager.isRegistered();

        if (account != null && account.isValid()) {
            String num = account.getMsisdn();
            if (num != null && num.length() == 10) {
                // Format: e.g. 033-XXXXXXXX or similar
                tvPhoneNumber.setText(num.substring(0, 3) + "-" + num.substring(3));
            } else {
                tvPhoneNumber.setText(num != null ? num : "Active Line");
            }
            tvRouterHost.setText("Router: " + account.getProxyHost());
            tvRealmInfo.setText("Realm: " + (account.getRealm() != null ? account.getRealm() : "ko.wln.ims.jio.com"));
        } else {
            tvPhoneNumber.setText("Searching Router...");
            tvRouterHost.setText("Router: Detecting...");
            tvRealmInfo.setText("Realm: Jio IMS");
        }

        // Live Registration status
        if (isReg) {
            llStatusPill.setBackgroundResource(R.drawable.bg_status_pill_green);
            ivStatusDot.setImageResource(R.drawable.ic_dot_green);
            tvStatusPill.setText("ONLINE");
            tvStatusPill.setTextColor(getResources().getColor(R.color.call_green));
            tvStatusDesc.setText("Status: Registered (Ready for Calls)");
            tvStatusDesc.setTextColor(getResources().getColor(R.color.call_green));
        } else {
            llStatusPill.setBackgroundResource(R.drawable.bg_status_pill_amber);
            ivStatusDot.setImageResource(R.drawable.ic_dot_amber);
            tvStatusPill.setText("CONNECTING");
            tvStatusPill.setTextColor(getResources().getColor(R.color.status_amber));
            tvStatusDesc.setText("Status: Connecting to router...");
            tvStatusDesc.setTextColor(getResources().getColor(R.color.status_amber));
        }

        // Companion Gateway display
        if (authManager != null) {
            String ip = (sipManager != null) ? sipManager.getLocalWifiIpAddress() : "";
            if (ip == null || ip.isEmpty()) {
                ip = "192.168.29.X";
            }
            tvGatewayInfo.setText("Companion Gateway: " + ip + ":8088");
            tvGatewayPin.setText("PIN: " + authManager.getPin());
            tvDiagIp.setText("Local IP: " + ip);
        }

        // Diagnostics
        if (account != null && account.getVirtualMac() != null && !account.getVirtualMac().isEmpty()) {
            tvDiagMac.setText("MAC: " + account.getVirtualMac().toUpperCase());
        }
        tvDiagAndroid.setText("OS: Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");

        if (JioTelecomManager.isSupported()) {
            updateTelecomStatusText();
            setupForceCallingAccountControl();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateAccountDisplay();
    }

    // --- JioRegistrationListener ---
    @Override
    public void onRegistrationProgress() {
        runOnUiThread(() -> {
            llStatusPill.setBackgroundResource(R.drawable.bg_status_pill_amber);
            ivStatusDot.setImageResource(R.drawable.ic_dot_amber);
            tvStatusPill.setText("CONNECTING");
            tvStatusPill.setTextColor(getResources().getColor(R.color.status_amber));
            tvStatusDesc.setText("Status: Connecting to Jio router...");
            tvStatusDesc.setTextColor(getResources().getColor(R.color.status_amber));
        });
    }

    @Override
    public void onRegistered() {
        runOnUiThread(() -> {
            updateAccountDisplay();
        });
    }

    @Override
    public void onRegistrationFailed(int statusCode, String reason) {
        runOnUiThread(() -> {
            llStatusPill.setBackgroundResource(R.drawable.bg_status_pill_red);
            ivStatusDot.setImageResource(R.drawable.ic_dot_red);
            tvStatusPill.setText("OFFLINE");
            tvStatusPill.setTextColor(getResources().getColor(R.color.call_red));
            tvStatusDesc.setText("Status: Registration Failed (" + statusCode + ")");
            tvStatusDesc.setTextColor(getResources().getColor(R.color.call_red));
        });
    }

    @Override
    public void onUnregistered() {
        runOnUiThread(() -> {
            llStatusPill.setBackgroundResource(R.drawable.bg_status_pill_red);
            ivStatusDot.setImageResource(R.drawable.ic_dot_red);
            tvStatusPill.setText("DISCONNECTED");
            tvStatusPill.setTextColor(getResources().getColor(R.color.call_red));
            tvStatusDesc.setText("Status: Disconnected");
            tvStatusDesc.setTextColor(getResources().getColor(R.color.call_red));
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (sipManager != null) {
            sipManager.removeRegistrationListener(this);
        }
    }
}
