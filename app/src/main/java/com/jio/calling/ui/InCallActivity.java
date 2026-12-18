package com.jio.calling.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.CallLog;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.jio.calling.R;
import com.jio.calling.audio.JioAudioManager;
import com.jio.calling.sip.JioCallListener;
import com.jio.calling.sip.JioPjsipCall;
import com.jio.calling.sip.JioSipManager;
import com.jio.calling.sip.JioVideoListener;
import com.jio.calling.util.JioCallLogHelper;

import org.pjsip.pjsua2.VideoWindow;
import org.pjsip.pjsua2.VideoWindowHandle;

import java.util.ArrayList;
import java.util.List;

/**
 * Active in-call screen for JioFiber landline voice & video calls.
 * Displays on top of the lockscreen / stock dialer as a standalone overlay.
 */
public class InCallActivity extends Activity implements JioCallListener, JioVideoListener {
    private static final String TAG = "InCallActivity";
    public static final String EXTRA_NUMBER = "extra_number";
    public static final String EXTRA_IS_INCOMING = "extra_is_incoming";
    public static final String EXTRA_IS_VIDEO = "extra_is_video";

    private static final int REQ_CALL_PERMISSIONS = 102;
    private static final int REQ_CAMERA_FOR_VIDEO = 103;

    private TextView tvCallNumber;
    private TextView tvCallStatus;
    private Chronometer chronometer;
    private View avatarContainer;
    private View dtmfGrid;
    private View remoteVideoContainer;
    private SurfaceView surfaceRemoteVideo;
    private SurfaceView surfaceLocalPreview;

    private ImageButton btnMute;
    private TextView tvMuteLabel;
    private ImageButton btnSpeaker;
    private TextView tvSpeakerLabel;
    private ImageButton btnVideo;
    private TextView tvVideoLabel;
    private View colSwitchCamera;
    private ImageButton btnSwitchCamera;
    private ImageButton btnKeypad;
    private TextView tvKeypadLabel;
    private ImageButton btnEndCall;

    private JioSipManager sipManager;
    private JioAudioManager audioManager;
    private String destinationNumber;
    private boolean isKeypadVisible = false;

    private boolean isIncoming = false;
    private boolean isVideoCall = false;
    private boolean hasRemoteVideo = false;
    private boolean fillRemoteVideo = true;
    private int lastRemoteVideoW = 0;
    private int lastRemoteVideoH = 0;
    private boolean autoSpeakerApplied = false;
    private long callStartMillis = 0;
    private long callConnectedElapsedRealtime = 0;
    private boolean hasLoggedCall = false;

    private VideoSurfaceHandler remoteVideoHandler;
    private VideoSurfaceHandler localPreviewHandler;

    private static class VideoSurfaceHandler implements SurfaceHolder.Callback {
        private final SurfaceHolder holder;
        private final JioSipManager sipManager;
        private VideoWindow videoWindow;
        private boolean active = false;
        private boolean surfaceReady = false;

        VideoSurfaceHandler(SurfaceHolder holder, JioSipManager sipManager) {
            this.holder = holder;
            this.sipManager = sipManager;
        }

        void setVideoWindow(VideoWindow vw) {
            this.videoWindow = vw;
            this.active = (vw != null);
            if (active && surfaceReady) {
                applySurface(holder);
            }
        }

        void resetVideoWindow(boolean detachSurface) {
            if (detachSurface && active && videoWindow != null) {
                applySurface(null);
            }
            this.active = false;
            this.videoWindow = null;
        }

        private void applySurface(SurfaceHolder h) {
            if (videoWindow == null) return;
            if (sipManager != null) {
                sipManager.ensureThreadRegistered();
            }
            try {
                VideoWindowHandle wh = new VideoWindowHandle();
                wh.getHandle().setWindow(h != null ? h.getSurface() : null);
                videoWindow.setWindow(wh);
            } catch (Exception e) {
                Log.w(TAG, "Error setting VideoWindow surface: " + e.getMessage());
            }
        }

        @Override
        public void surfaceCreated(SurfaceHolder holder) {
            surfaceReady = true;
            if (active) {
                applySurface(holder);
            }
        }

        @Override
        public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            surfaceReady = true;
            if (active) {
                applySurface(holder);
            }
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder holder) {
            surfaceReady = false;
            if (active) {
                applySurface(null);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD |
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        setContentView(R.layout.activity_in_call);
        setVolumeControlStream(android.media.AudioManager.STREAM_VOICE_CALL);

        sipManager = JioSipManager.getInstance(this);

        tvCallNumber = findViewById(R.id.tv_call_number);
        tvCallStatus = findViewById(R.id.tv_call_status);
        chronometer = findViewById(R.id.call_chronometer);
        avatarContainer = findViewById(R.id.avatar_container);
        dtmfGrid = findViewById(R.id.dtmf_grid);
        remoteVideoContainer = findViewById(R.id.remote_video_container);
        surfaceRemoteVideo = findViewById(R.id.surface_remote_video);
        surfaceLocalPreview = findViewById(R.id.surface_local_preview);

        surfaceLocalPreview.setZOrderMediaOverlay(true);
        remoteVideoHandler = new VideoSurfaceHandler(surfaceRemoteVideo.getHolder(), sipManager);
        localPreviewHandler = new VideoSurfaceHandler(surfaceLocalPreview.getHolder(), sipManager);
        surfaceRemoteVideo.getHolder().addCallback(remoteVideoHandler);
        surfaceLocalPreview.getHolder().addCallback(localPreviewHandler);
        surfaceRemoteVideo.setOnClickListener(v -> {
            if (hasRemoteVideo && lastRemoteVideoW > 0 && lastRemoteVideoH > 0) {
                fillRemoteVideo = !fillRemoteVideo;
                applyRemoteAspectRatio(lastRemoteVideoW, lastRemoteVideoH);
            }
        });

        btnMute = findViewById(R.id.btn_mute);
        tvMuteLabel = findViewById(R.id.tv_mute_label);
        btnSpeaker = findViewById(R.id.btn_speaker);
        tvSpeakerLabel = findViewById(R.id.tv_speaker_label);
        btnVideo = findViewById(R.id.btn_video);
        tvVideoLabel = findViewById(R.id.tv_video_label);
        colSwitchCamera = findViewById(R.id.col_switch_camera);
        btnSwitchCamera = findViewById(R.id.btn_switch_camera);
        btnKeypad = findViewById(R.id.btn_keypad);
        tvKeypadLabel = findViewById(R.id.tv_keypad_label);
        btnEndCall = findViewById(R.id.btn_end_call);

        callStartMillis = System.currentTimeMillis();
        String rawNumber = getIntent().getStringExtra(EXTRA_NUMBER);
        destinationNumber = JioCallLogHelper.normalizeNumber(rawNumber);
        if (destinationNumber == null || destinationNumber.isEmpty()) {
            destinationNumber = "Unknown";
        }
        isIncoming = getIntent().getBooleanExtra(EXTRA_IS_INCOMING, false);
        isVideoCall = getIntent().getBooleanExtra(EXTRA_IS_VIDEO, false);

        tvCallNumber.setText(destinationNumber);
        tvCallStatus.setText(isIncoming ? "Connecting..." : (isVideoCall ? "Video Calling..." : "Calling..."));

        sipManager.addCallListener(this);
        sipManager.addVideoListener(this);

        if (sipManager.isActiveCallVideo()) {
            isVideoCall = true;
        }

        audioManager = new JioAudioManager(this);
        audioManager.startCallAudio();
        if (isVideoCall && !audioManager.isSpeakerphoneOn()) {
            audioManager.toggleSpeakerphone();
            autoSpeakerApplied = true;
        }

        requestCallPermissions();
        setupControls();
        setupDtmfPad();
        syncActiveVideoState();
    }

    private void requestCallPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            List<String> needed = new ArrayList<>();
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.RECORD_AUDIO);
            }
            if (isVideoCall && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.CAMERA);
            }
            if (!needed.isEmpty()) {
                ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_CALL_PERMISSIONS);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (sipManager == null) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            sipManager.refreshVideoDevices();
            if (requestCode == REQ_CAMERA_FOR_VIDEO) {
                if (!sipManager.setCameraEnabled(true)) {
                    Toast.makeText(this, "Unable to start camera", Toast.LENGTH_SHORT).show();
                }
            } else if (isVideoCall && sipManager.getActiveCall() != null) {
                sipManager.getActiveCall().updateVideoMedia();
            }
            updateVideoControls();
        } else if (requestCode == REQ_CAMERA_FOR_VIDEO) {
            Toast.makeText(this, "Camera permission is required for video", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        callStartMillis = System.currentTimeMillis();
        callConnectedElapsedRealtime = 0;
        hasLoggedCall = false;
        autoSpeakerApplied = false;
        if (intent != null) {
            String num = intent.getStringExtra(EXTRA_NUMBER);
            if (num != null && !num.isEmpty()) {
                destinationNumber = JioCallLogHelper.normalizeNumber(num);
                tvCallNumber.setText(destinationNumber);
            }
            isIncoming = intent.getBooleanExtra(EXTRA_IS_INCOMING, isIncoming);
            isVideoCall = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
                    || (sipManager != null && sipManager.isActiveCallVideo());
        }
        tvCallStatus.removeCallbacks(finishRunnable);
        btnEndCall.setEnabled(true);
        tvCallStatus.setText(isIncoming ? "Connecting..." : (isVideoCall ? "Video Calling..." : "Calling..."));
        syncActiveVideoState();
        updateVideoControls();
    }

    private void setupControls() {
        updateMuteButton();
        updateSpeakerButton();
        updateVideoControls();

        btnMute.setOnClickListener(v -> {
            if (audioManager != null) {
                audioManager.toggleMute();
                updateMuteButton();
            }
        });

        btnSpeaker.setOnClickListener(v -> {
            if (audioManager != null) {
                audioManager.toggleSpeakerphone();
                updateSpeakerButton();
            }
        });

        btnVideo.setOnClickListener(v -> {
            if (sipManager == null) return;
            boolean currentlyOn = sipManager.isCameraEnabled();
            if (!currentlyOn) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_FOR_VIDEO);
                    return;
                }
                if (audioManager != null && !audioManager.isSpeakerphoneOn() && !autoSpeakerApplied) {
                    audioManager.toggleSpeakerphone();
                    autoSpeakerApplied = true;
                    updateSpeakerButton();
                }
                if (!sipManager.setCameraEnabled(true)) {
                    Toast.makeText(this, "Unable to start camera", Toast.LENGTH_SHORT).show();
                }
            } else {
                sipManager.setCameraEnabled(false);
            }
            updateVideoControls();
        });

        btnSwitchCamera.setOnClickListener(v -> {
            if (sipManager != null) {
                if (!sipManager.switchCamera()) {
                    Toast.makeText(this, "Could not switch camera", Toast.LENGTH_SHORT).show();
                } else {
                    sipManager.setCaptureOrientation(getWindowManager().getDefaultDisplay().getRotation());
                }
            }
        });

        btnKeypad.setOnClickListener(v -> toggleKeypad(!isKeypadVisible));

        btnEndCall.setOnClickListener(v -> {
            tvCallStatus.setText("Ending call...");
            btnEndCall.setEnabled(false);
            clearVideoSurfaces(true);
            if (sipManager != null) {
                sipManager.hangupCall();
            }
            finishCall();
        });
    }

    private void syncActiveVideoState() {
        if (sipManager == null) return;
        JioPjsipCall call = sipManager.getActiveCall();
        if (call != null) {
            VideoWindow remoteWin = call.getVideoWindow();
            VideoWindow localPrevWin = call.getVideoPreviewWindow();
            boolean camOn = call.isVideoPreviewStarted();
            if (remoteWin != null || camOn) {
                onVideoMediaAvailable(remoteWin, localPrevWin, camOn);
                if (call.getRemoteVideoWidth() > 0 && call.getRemoteVideoHeight() > 0) {
                    onRemoteVideoSizeChanged(call.getRemoteVideoWidth(), call.getRemoteVideoHeight());
                }
            }
        }
    }

    private void toggleKeypad(boolean show) {
        isKeypadVisible = show;
        if (dtmfGrid != null) {
            dtmfGrid.setVisibility(isKeypadVisible ? View.VISIBLE : View.GONE);
        }
        if (avatarContainer != null) {
            avatarContainer.setVisibility((isKeypadVisible || hasRemoteVideo) ? View.GONE : View.VISIBLE);
        }
        if (btnKeypad != null) {
            btnKeypad.setBackgroundResource(isKeypadVisible ? R.drawable.bg_action_circle_active : R.drawable.bg_action_circle);
        }
        if (tvKeypadLabel != null) {
            tvKeypadLabel.setText(isKeypadVisible ? "Hide" : "Dialpad");
            tvKeypadLabel.setTextColor(getResources().getColor(isKeypadVisible ? R.color.accent : R.color.text_secondary));
        }
    }

    private void updateMuteButton() {
        if (audioManager == null || btnMute == null) return;
        boolean muted = audioManager.isMuted();
        btnMute.setBackgroundResource(muted ? R.drawable.bg_action_circle_red : R.drawable.bg_action_circle);
        if (tvMuteLabel != null) {
            tvMuteLabel.setText(muted ? "Muted" : "Mute");
            tvMuteLabel.setTextColor(getResources().getColor(muted ? R.color.call_red : R.color.text_secondary));
        }
    }

    private void updateSpeakerButton() {
        if (audioManager == null || btnSpeaker == null) return;
        boolean speaker = audioManager.isSpeakerphoneOn();
        btnSpeaker.setBackgroundResource(speaker ? R.drawable.bg_action_circle_green : R.drawable.bg_action_circle);
        if (tvSpeakerLabel != null) {
            tvSpeakerLabel.setText(speaker ? "Speaker ON" : "Speaker");
            tvSpeakerLabel.setTextColor(getResources().getColor(speaker ? R.color.call_green : R.color.text_secondary));
        }
    }

    private void updateVideoControls() {
        boolean cameraOn = sipManager != null && sipManager.isCameraEnabled();
        if (btnVideo != null) {
            btnVideo.setBackgroundResource(cameraOn ? R.drawable.bg_action_circle_green : R.drawable.bg_action_circle);
        }
        if (tvVideoLabel != null) {
            tvVideoLabel.setText(cameraOn ? "Cam ON" : "Video");
            tvVideoLabel.setTextColor(ContextCompat.getColor(this, cameraOn ? R.color.call_green : R.color.text_secondary));
        }
        if (colSwitchCamera != null) {
            boolean showFlip = cameraOn && sipManager != null && sipManager.canSwitchCamera();
            colSwitchCamera.setVisibility(showFlip ? View.VISIBLE : View.GONE);
        }
    }

    private void setupDtmfPad() {
        int[] buttonIds = {
            R.id.btn_dtmf_1, R.id.btn_dtmf_2, R.id.btn_dtmf_3,
            R.id.btn_dtmf_4, R.id.btn_dtmf_5, R.id.btn_dtmf_6,
            R.id.btn_dtmf_7, R.id.btn_dtmf_8, R.id.btn_dtmf_9,
            R.id.btn_dtmf_star, R.id.btn_dtmf_0, R.id.btn_dtmf_hash
        };

        View.OnClickListener dtmfClick = v -> {
            Button b = (Button) v;
            String digit = b.getText().toString();
            if (sipManager != null) {
                sipManager.sendDtmf(digit);
            }
        };

        for (int id : buttonIds) {
            Button b = findViewById(id);
            if (b != null) {
                b.setOnClickListener(dtmfClick);
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (sipManager != null) {
            sipManager.setCaptureOrientation(getWindowManager().getDefaultDisplay().getRotation());
        }
    }

    @Override
    public void onBackPressed() {
        if (isKeypadVisible) {
            toggleKeypad(false);
            return;
        }
        moveTaskToBack(true);
    }

    private void clearVideoSurfaces(boolean detachSurface) {
        hasRemoteVideo = false;
        if (localPreviewHandler != null) {
            localPreviewHandler.resetVideoWindow(detachSurface);
        }
        if (remoteVideoHandler != null) {
            remoteVideoHandler.resetVideoWindow(detachSurface);
        }
        if (surfaceLocalPreview != null) {
            surfaceLocalPreview.setVisibility(View.GONE);
        }
        if (remoteVideoContainer != null) {
            remoteVideoContainer.setVisibility(View.GONE);
        }
        if (avatarContainer != null && !isKeypadVisible) {
            avatarContainer.setVisibility(View.VISIBLE);
        }
    }

    private void finishCall() {
        clearVideoSurfaces(false);
        if (!hasLoggedCall) {
            hasLoggedCall = true;
            long durationSec = 0;
            if (callConnectedElapsedRealtime > 0) {
                durationSec = (SystemClock.elapsedRealtime() - callConnectedElapsedRealtime) / 1000;
            }
            int callType = isIncoming ? CallLog.Calls.INCOMING_TYPE : CallLog.Calls.OUTGOING_TYPE;
            JioCallLogHelper.logCall(this, destinationNumber, callType, callStartMillis, durationSec);
        }

        if (chronometer != null) {
            chronometer.stop();
        }
        if (audioManager != null) {
            audioManager.stopCallAudio();
        }
        finish();
    }

    private final Runnable finishRunnable = this::finishCall;

    // --- JioCallListener ---
    @Override
    public void onCallConnecting() {
        runOnUiThread(() -> {
            tvCallStatus.removeCallbacks(finishRunnable);
            btnEndCall.setEnabled(true);
            tvCallStatus.setText(isIncoming ? "Connecting..." : (isVideoCall ? "Video Calling..." : "Calling..."));
        });
    }

    @Override
    public void onCallRinging() {
        runOnUiThread(() -> {
            tvCallStatus.removeCallbacks(finishRunnable);
            btnEndCall.setEnabled(true);
            tvCallStatus.setText("Ringing...");
        });
    }

    @Override
    public void onCallEstablished() {
        runOnUiThread(() -> {
            tvCallStatus.removeCallbacks(finishRunnable);
            btnEndCall.setEnabled(true);
            tvCallStatus.setText("Connected");
            callConnectedElapsedRealtime = SystemClock.elapsedRealtime();
            chronometer.setBase(callConnectedElapsedRealtime);
            chronometer.setVisibility(View.VISIBLE);
            chronometer.start();
            if (audioManager != null) {
                audioManager.applyCallAudioRouting();
            }
            if (sipManager != null) {
                sipManager.connectActiveCallMedia();
                sipManager.setCaptureOrientation(getWindowManager().getDefaultDisplay().getRotation());
                syncActiveVideoState();
            }
            updateVideoControls();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (audioManager != null) {
            audioManager.applyCallAudioRouting();
            updateSpeakerButton();
            updateMuteButton();
        }
        if (sipManager != null) {
            sipManager.connectActiveCallMedia();
            sipManager.setCaptureOrientation(getWindowManager().getDefaultDisplay().getRotation());
            syncActiveVideoState();
        }
        updateVideoControls();
    }

    @Override
    public void onCallTerminated(String reason) {
        runOnUiThread(() -> {
            if (sipManager != null && sipManager.isCallActive()) {
                return;
            }
            clearVideoSurfaces(false);
            tvCallStatus.setText(reason != null ? reason : "Call Ended");
            btnEndCall.setEnabled(false);
            tvCallStatus.removeCallbacks(finishRunnable);
            tvCallStatus.postDelayed(finishRunnable, 1200);
        });
    }

    @Override
    public void onCallIncoming(String num, String name) {}

    // --- JioVideoListener ---
    @Override
    public void onVideoMediaAvailable(VideoWindow remoteWindow, VideoWindow localPreviewWindow, boolean isCameraActive) {
        runOnUiThread(() -> {
            if (isFinishing()) return;
            isVideoCall = true;
            if (sipManager != null) {
                sipManager.setCaptureOrientation(getWindowManager().getDefaultDisplay().getRotation());
            }

            if (remoteWindow != null) {
                hasRemoteVideo = true;
                remoteVideoContainer.setVisibility(View.VISIBLE);
                if (avatarContainer != null) {
                    avatarContainer.setVisibility(View.GONE);
                }
                remoteVideoHandler.setVideoWindow(remoteWindow);
                if (audioManager != null && !audioManager.isSpeakerphoneOn() && !autoSpeakerApplied) {
                    audioManager.toggleSpeakerphone();
                    autoSpeakerApplied = true;
                    updateSpeakerButton();
                }
            }

            if (isCameraActive && localPreviewWindow != null) {
                surfaceLocalPreview.setVisibility(View.VISIBLE);
                localPreviewHandler.setVideoWindow(localPreviewWindow);
            } else {
                localPreviewHandler.resetVideoWindow(false);
                surfaceLocalPreview.setVisibility(View.GONE);
            }

            updateVideoControls();
        });
    }

    @Override
    public void onRemoteVideoSizeChanged(int width, int height) {
        runOnUiThread(() -> {
            lastRemoteVideoW = width;
            lastRemoteVideoH = height;
            applyRemoteAspectRatio(width, height);
        });
    }

    private void applyRemoteAspectRatio(int videoW, int videoH) {
        if (videoW <= 0 || videoH <= 0 || remoteVideoContainer == null || surfaceRemoteVideo == null) {
            return;
        }
        lastRemoteVideoW = videoW;
        lastRemoteVideoH = videoH;
        int containerW = remoteVideoContainer.getMeasuredWidth();
        int containerH = remoteVideoContainer.getMeasuredHeight();
        if (containerW <= 0 || containerH <= 0) {
            remoteVideoContainer.post(() -> applyRemoteAspectRatio(videoW, videoH));
            return;
        }

        int targetW;
        int targetH;
        if (fillRemoteVideo) {
            // Center-crop: fill entire screen while preserving aspect ratio
            targetW = containerW;
            targetH = (int) ((double) containerW * videoH / videoW);
            if (targetH < containerH) {
                targetH = containerH;
                targetW = (int) ((double) containerH * videoW / videoH);
            }
        } else {
            // Fit-center: show full uncropped frame inside container
            targetW = containerW;
            targetH = (int) ((double) containerW * videoH / videoW);
            if (targetH > containerH) {
                targetH = containerH;
                targetW = (int) ((double) containerH * videoW / videoH);
            }
        }

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(targetW, targetH);
        params.gravity = Gravity.CENTER;
        surfaceRemoteVideo.setLayoutParams(params);
    }

    @Override
    public void onVideoStopped() {
        runOnUiThread(() -> {
            clearVideoSurfaces(false);
            updateVideoControls();
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clearVideoSurfaces(false);
        if (!hasLoggedCall) {
            hasLoggedCall = true;
            long durationSec = 0;
            if (callConnectedElapsedRealtime > 0) {
                durationSec = (SystemClock.elapsedRealtime() - callConnectedElapsedRealtime) / 1000;
            }
            int callType = isIncoming ? CallLog.Calls.INCOMING_TYPE : CallLog.Calls.OUTGOING_TYPE;
            JioCallLogHelper.logCall(this, destinationNumber, callType, callStartMillis, durationSec);
        }
        if (sipManager != null) {
            sipManager.removeCallListener(this);
            sipManager.removeVideoListener(this);
        }
        if (audioManager != null) {
            audioManager.stopCallAudio();
        }
    }
}
