package com.jio.calling.sip;

import org.pjsip.pjsua2.VideoWindow;

/**
 * Callback interface for PJSIP video stream and surface events.
 */
public interface JioVideoListener {
    void onVideoMediaAvailable(VideoWindow remoteWindow, VideoWindow localPreviewWindow, boolean isCameraActive);
    void onRemoteVideoSizeChanged(int width, int height);
    void onVideoStopped();
}
