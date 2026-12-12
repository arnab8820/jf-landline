package com.jio.calling.telecom;

import android.annotation.TargetApi;
import android.os.Build;
import android.telecom.Call;
import android.telecom.InCallService;
import android.util.Log;

/**
 * Minimal InCallService so Android allows Jio Landline to be selected as the Default Phone App.
 */
@TargetApi(Build.VERSION_CODES.M)
public class JioInCallService extends InCallService {
    private static final String TAG = "JioInCallService";

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        Log.i(TAG, "onCallAdded: " + (call != null ? call.getDetails() : "null"));
    }

    @Override
    public void onCallRemoved(Call call) {
        super.onCallRemoved(call);
        Log.i(TAG, "onCallRemoved");
    }
}
