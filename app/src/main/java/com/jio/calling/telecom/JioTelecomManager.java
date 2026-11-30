package com.jio.calling.telecom;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telecom.VideoProfile;
import android.util.Log;

import com.jio.calling.model.JioAccount;
import com.jio.calling.provisioning.JioAccountStorage;
import com.jio.calling.util.AppPreferences;

/**
 * Helper coordinating Android TelecomManager and Calling Accounts for Android 6.0+ (API 23+).
 * Safely guards all Telecom class references to ensure zero VerifyError or runtime crashes on KitKat (API 19).
 */
public class JioTelecomManager {
    private static final String TAG = "JioTelecomManager";

    /**
     * Checks if this Android device supports Telecom Calling Accounts (requires API 23+).
     */
    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
    }

    /**
     * Registers the Jio Landline PhoneAccount with Android Telecom if supported and enabled.
     */
    public static boolean registerPhoneAccount(Context context) {
        if (!isSupported()) {
            Log.d(TAG, "Telecom Calling Accounts not supported on API < 23");
            return false;
        }
        return Api23Impl.registerPhoneAccount(context);
    }

    /**
     * Unregisters the Jio Landline PhoneAccount from Android Telecom.
     */
    public static void unregisterPhoneAccount(Context context) {
        if (!isSupported()) return;
        Api23Impl.unregisterPhoneAccount(context);
    }

    /**
     * Checks if the Jio Landline PhoneAccount is currently registered and enabled in Android Settings.
     */
    public static boolean isPhoneAccountEnabled(Context context) {
        if (!isSupported()) return false;
        return Api23Impl.isPhoneAccountEnabled(context);
    }

    /**
     * Checks if the PhoneAccount is registered with TelecomManager (regardless of whether user toggled it in Settings).
     */
    public static boolean isPhoneAccountRegistered(Context context) {
        if (!isSupported()) return false;
        return Api23Impl.isPhoneAccountRegistered(context);
    }

    /**
     * Launches the system Android Calling Accounts settings screen.
     */
    public static boolean openCallingAccountsSettings(Context context) {
        if (!isSupported()) return false;
        return Api23Impl.openCallingAccountsSettings(context);
    }

    /**
     * Notifies Android Telecom of an incoming call, launching the system incoming call UI.
     */
    public static boolean addNewIncomingCall(Context context, String remoteNumber, String remoteName) {
        return addNewIncomingCall(context, remoteNumber, remoteName, false);
    }

    public static boolean addNewIncomingCall(Context context, String remoteNumber, String remoteName, boolean isVideo) {
        if (!isSupported()) return false;
        return Api23Impl.addNewIncomingCall(context, remoteNumber, remoteName, isVideo);
    }

    /**
     * Places an outgoing call through Android Telecom using the registered Jio PhoneAccount.
     */
    public static boolean placeCall(Context context, String number) {
        return placeCall(context, number, false);
    }

    public static boolean placeCall(Context context, String number, boolean isVideo) {
        if (!isSupported()) return false;
        return Api23Impl.placeCall(context, number, isVideo);
    }

    /**
     * Isolated inner class holding all direct references to android.telecom.* and android.graphics.drawable.Icon.
     * Dalvik / ART will ONLY load this class on API 23+, completely preventing any class resolution crash on KitKat.
     */
    @TargetApi(Build.VERSION_CODES.M)
    private static class Api23Impl {
        private static final String ACCOUNT_ID = "jio_landline_voip";

        static PhoneAccountHandle getHandle(Context context) {
            ComponentName componentName = new ComponentName(context, JioConnectionService.class);
            return new PhoneAccountHandle(componentName, ACCOUNT_ID);
        }

        static boolean registerPhoneAccount(Context context) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm == null) return false;

                PhoneAccountHandle handle = getHandle(context);
                JioAccount account = JioAccountStorage.load(context);
                String number = (account != null && account.getMsisdn() != null && !account.getMsisdn().isEmpty())
                        ? account.getMsisdn()
                        : "Jio Landline";

                int capabilities = PhoneAccount.CAPABILITY_CALL_PROVIDER | PhoneAccount.CAPABILITY_VIDEO_CALLING;
                if (Build.VERSION.SDK_INT >= 28) {
                    capabilities |= PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING;
                }

                PhoneAccount.Builder builder = PhoneAccount.builder(handle, "Jio Landline (" + number + ")")
                        .setCapabilities(capabilities)
                        .setAddress(Uri.fromParts("tel", number, null))
                        .setSubscriptionAddress(Uri.fromParts("tel", number, null))
                        .setShortDescription("JioFiber VoIP Landline")
                        .addSupportedUriScheme("tel")
                        .addSupportedUriScheme("sip");

                try {
                    builder.setIcon(Icon.createWithResource(context, android.R.drawable.sym_action_call));
                } catch (Throwable ignored) {}

                tm.registerPhoneAccount(builder.build());
                Log.i(TAG, "Successfully registered PhoneAccount with TelecomManager: " + number);
                return true;
            } catch (Exception e) {
                Log.e(TAG, "Failed to register PhoneAccount: " + e.getMessage(), e);
                return false;
            }
        }

        static void unregisterPhoneAccount(Context context) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    tm.unregisterPhoneAccount(getHandle(context));
                    Log.i(TAG, "Unregistered PhoneAccount from TelecomManager");
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to unregister PhoneAccount: " + e.getMessage());
            }
        }

        static boolean isPhoneAccountRegistered(Context context) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    PhoneAccount account = tm.getPhoneAccount(getHandle(context));
                    return account != null;
                }
            } catch (Exception e) {
                Log.w(TAG, "Error checking PhoneAccount registration: " + e.getMessage());
            }
            return false;
        }

        static boolean isPhoneAccountEnabled(Context context) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    PhoneAccount account = tm.getPhoneAccount(getHandle(context));
                    return account != null && account.isEnabled();
                }
            } catch (Exception e) {
                Log.w(TAG, "Error checking PhoneAccount enabled state: " + e.getMessage());
            }
            return false;
        }

        static boolean openCallingAccountsSettings(Context context) {
            try {
                Intent intent = new Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
                return true;
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch ACTION_CHANGE_PHONE_ACCOUNTS: " + e.getMessage());
                try {
                    // Fallback to stock phone call settings
                    Intent fallback = new Intent(Intent.ACTION_MAIN);
                    fallback.setClassName("com.android.phone", "com.android.phone.CallFeaturesSetting");
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(fallback);
                    return true;
                } catch (Exception ignored) {}
                return false;
            }
        }

        static boolean addNewIncomingCall(Context context, String remoteNumber, String remoteName, boolean isVideo) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm == null) return false;

                PhoneAccountHandle handle = getHandle(context);
                Bundle extras = new Bundle();
                Uri callerUri = Uri.fromParts("tel", remoteNumber != null ? remoteNumber : "", null);
                extras.putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, callerUri);
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle);
                extras.putInt(TelecomManager.EXTRA_INCOMING_VIDEO_STATE,
                        isVideo ? VideoProfile.STATE_BIDIRECTIONAL : VideoProfile.STATE_AUDIO_ONLY);
                extras.putBoolean("IS_VIDEO", isVideo);
                if (remoteName != null) {
                    extras.putString("REMOTE_NAME", remoteName);
                }

                tm.addNewIncomingCall(handle, extras);
                Log.i(TAG, "Successfully injected incoming call into TelecomManager: " + remoteNumber + " (video=" + isVideo + ")");
                return true;
            } catch (Exception e) {
                Log.e(TAG, "Failed to inject incoming call into TelecomManager: " + e.getMessage(), e);
                return false;
            }
        }

        static boolean placeCall(Context context, String number, boolean isVideo) {
            try {
                TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (tm == null) return false;

                PhoneAccountHandle handle = getHandle(context);
                Bundle extras = new Bundle();
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle);
                if (isVideo) {
                    extras.putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL);
                }
                Uri uri = Uri.fromParts("tel", number != null ? number : "", null);
                tm.placeCall(uri, extras);
                Log.i(TAG, "Successfully placed call via TelecomManager to: " + number + " (video=" + isVideo + ")");
                return true;
            } catch (Exception e) {
                Log.e(TAG, "Failed to placeCall via TelecomManager: " + e.getMessage(), e);
                return false;
            }
        }
    }
}
