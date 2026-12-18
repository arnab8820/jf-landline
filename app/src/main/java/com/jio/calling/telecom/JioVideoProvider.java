package com.jio.calling.telecom;

import android.annotation.TargetApi;
import android.net.Uri;
import android.os.Build;
import android.telecom.Connection;
import android.telecom.VideoProfile;
import android.util.Log;
import android.view.Surface;

import com.jio.calling.sip.JioPjsipCall;
import com.jio.calling.sip.JioSipManager;
import com.jio.calling.sip.JioVideoListener;

import org.pjsip.pjsua2.VideoWindow;
import org.pjsip.pjsua2.VideoWindowHandle;

/**
 * Bridges Android Telecom's Connection.VideoProvider surfaces and session requests
 * to PJSIP's VideoWindow and VideoPreview for native system dialer video calling.
 */
@TargetApi(Build.VERSION_CODES.M)
public class JioVideoProvider extends Connection.VideoProvider implements JioVideoListener {
    private static final String TAG = "JioVideoProvider";

    private final JioConnection connection;
    private final JioSipManager sipManager;

    private Surface previewSurface;
    private Surface displaySurface;
    private VideoWindow remoteWindow;
    private VideoWindow localPreviewWindow;
    private boolean isCameraActive = false;
    private boolean pendingVideoStart = false;
    private String currentCameraId = "front";

    public JioVideoProvider(JioConnection connection, JioSipManager sipManager) {
        this.connection = connection;
        this.sipManager = sipManager;
        this.sipManager.addVideoListener(this);
    }

    public void cleanup() {
        sipManager.removeVideoListener(this);
        previewSurface = null;
        displaySurface = null;
        remoteWindow = null;
        localPreviewWindow = null;
    }

    private void applySurface(VideoWindow win, Surface surface) {
        if (win == null) return;
        sipManager.ensureThreadRegistered();
        try {
            VideoWindowHandle wh = new VideoWindowHandle();
            wh.getHandle().setWindow(surface);
            win.setWindow(wh);
        } catch (Exception e) {
            Log.w(TAG, "applySurface error: " + e.getMessage());
        }
    }

    @Override
    public void onSetCamera(String cameraId) {
        Log.i(TAG, "onSetCamera: " + cameraId);
        if (cameraId == null) {
            sipManager.setCameraEnabled(false);
            isCameraActive = false;
            handleCallSessionEvent(SESSION_EVENT_TX_STOP);
            return;
        }
        if (!sipManager.hasCameraPermission()) {
            handleCallSessionEvent(SESSION_EVENT_CAMERA_PERMISSION_ERROR);
            return;
        }
        boolean wantFront = !cameraId.equals("0") && !cameraId.equalsIgnoreCase("back");
        boolean currentlyFront = (sipManager.getCurrentCaptureDeviceId() == sipManager.getFrontCameraDevId());
        if (pendingVideoStart || sipManager.isCameraEnabled()) {
            // Video upgrade / start is already active or awaiting SDP 200 OK
            isCameraActive = true;
            handleCallSessionEvent(SESSION_EVENT_CAMERA_READY);
            if (wantFront != currentlyFront && !cameraId.equals(currentCameraId)) {
                sipManager.switchCamera();
            }
        } else if (!isCameraActive) {
            if (sipManager.setCameraEnabled(true)) {
                isCameraActive = true;
                handleCallSessionEvent(SESSION_EVENT_CAMERA_READY);
                handleCallSessionEvent(SESSION_EVENT_TX_START);
            } else {
                handleCallSessionEvent(SESSION_EVENT_CAMERA_FAILURE);
            }
        } else if (wantFront != currentlyFront && !cameraId.equals(currentCameraId)) {
            sipManager.switchCamera();
        }
        currentCameraId = cameraId;
    }

    @Override
    public void onSetPreviewSurface(Surface surface) {
        Log.i(TAG, "onSetPreviewSurface: " + (surface != null ? "valid" : "null"));
        this.previewSurface = surface;
        if (localPreviewWindow != null) {
            applySurface(localPreviewWindow, surface);
        }
    }

    @Override
    public void onSetDisplaySurface(Surface surface) {
        Log.i(TAG, "onSetDisplaySurface: " + (surface != null ? "valid" : "null"));
        this.displaySurface = surface;
        if (remoteWindow != null) {
            applySurface(remoteWindow, surface);
        }
    }

    @Override
    public void onSetDeviceOrientation(int rotationDegrees) {
        int surfaceRotation;
        switch (rotationDegrees) {
            case 90:
                surfaceRotation = Surface.ROTATION_90;
                break;
            case 180:
                surfaceRotation = Surface.ROTATION_180;
                break;
            case 270:
                surfaceRotation = Surface.ROTATION_270;
                break;
            default:
                surfaceRotation = Surface.ROTATION_0;
                break;
        }
        sipManager.setCaptureOrientation(surfaceRotation);
    }

    @Override
    public void onSetZoom(float value) {
        // Not supported by PJSIP Android capture driver
    }

    @Override
    public void onSendSessionModifyRequest(VideoProfile fromProfile, VideoProfile toProfile) {
        Log.i(TAG, "onSendSessionModifyRequest: " + (fromProfile != null ? fromProfile.getVideoState() : -1)
                + " -> " + (toProfile != null ? toProfile.getVideoState() : -1));
        if (toProfile == null) {
            receiveSessionModifyResponse(SESSION_MODIFY_REQUEST_INVALID, fromProfile, fromProfile);
            return;
        }
        boolean enableTx = VideoProfile.isTransmissionEnabled(toProfile.getVideoState());
        if (enableTx) {
            pendingVideoStart = true;
        }
        boolean ok = sipManager.setCameraEnabled(enableTx);
        if (ok) {
            connection.setVideoState(toProfile.getVideoState());
            receiveSessionModifyResponse(SESSION_MODIFY_REQUEST_SUCCESS, fromProfile, toProfile);
        } else {
            pendingVideoStart = false;
            receiveSessionModifyResponse(SESSION_MODIFY_REQUEST_FAIL, fromProfile, fromProfile);
        }
    }

    @Override
    public void onSendSessionModifyResponse(VideoProfile responseProfile) {
        Log.i(TAG, "onSendSessionModifyResponse: " + (responseProfile != null ? responseProfile.getVideoState() : -1));
        if (responseProfile != null) {
            boolean enableTx = VideoProfile.isTransmissionEnabled(responseProfile.getVideoState());
            sipManager.setCameraEnabled(enableTx);
            connection.setVideoState(responseProfile.getVideoState());
        }
    }

    @Override
    public void onRequestCameraCapabilities() {
        changeCameraCapabilities(new VideoProfile.CameraCapabilities(640, 480));
    }

    @Override
    public void onRequestConnectionDataUsage() {
        setCallDataUsage(0);
    }

    @Override
    public void onSetPauseImage(Uri uri) {
        // Not implemented
    }

    // --- JioVideoListener ---

    @Override
    public void onVideoMediaAvailable(VideoWindow remoteWindow, VideoWindow localPreviewWindow, boolean isCameraActive) {
        this.remoteWindow = remoteWindow;
        this.localPreviewWindow = localPreviewWindow;
        this.isCameraActive = isCameraActive;
        this.pendingVideoStart = false;

        if (remoteWindow != null && displaySurface != null) {
            applySurface(remoteWindow, displaySurface);
            handleCallSessionEvent(SESSION_EVENT_RX_RESUME);
        }
        if (localPreviewWindow != null && previewSurface != null && isCameraActive) {
            applySurface(localPreviewWindow, previewSurface);
            handleCallSessionEvent(SESSION_EVENT_TX_START);
        }
        JioPjsipCall call = sipManager.getActiveCall();
        if (call != null && call.getRemoteVideoWidth() > 0 && call.getRemoteVideoHeight() > 0) {
            changePeerDimensions(call.getRemoteVideoWidth(), call.getRemoteVideoHeight());
        }
    }

    @Override
    public void onRemoteVideoSizeChanged(int width, int height) {
        if (width > 0 && height > 0) {
            changePeerDimensions(width, height);
        }
    }

    @Override
    public void onVideoStopped() {
        remoteWindow = null;
        localPreviewWindow = null;
        isCameraActive = false;
        pendingVideoStart = false;
        handleCallSessionEvent(SESSION_EVENT_TX_STOP);
        handleCallSessionEvent(SESSION_EVENT_RX_PAUSE);
    }
}
