package com.lumen.capture;

import android.content.Intent;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Starts a recording without the microphone. It runs in the headset's shell through app_process, not
 * inside the app: the camera service has a start call that says whether to include the microphone,
 * and only privileged callers such as the shell may use it.
 *
 * <p>The call number belongs to the camera app's private interface, so a headset update could change
 * it. {@link Recorder} therefore checks what was actually recorded and stops if the microphone was on.
 */
public final class MicFreeStart {
    private static final String CAMERA = "com.oculus.metacam";
    private static final String INTERFACE = "com.oculus.metacam.ipc.ICaptureServiceBinder";
    private static final int START_CAPTURING_TO_DISK = 2;

    private MicFreeStart() {
    }

    public static void main(String[] args) throws Exception {
        Intent service = new Intent().setClassName(CAMERA, CAMERA + ".capture.CaptureService");
        Object manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        IBinder camera = (IBinder) Class.forName("android.app.IActivityManager")
                .getMethod("peekService", Intent.class, String.class, String.class)
                .invoke(manager, service, null, "com.android.shell");
        if (camera == null || !INTERFACE.equals(camera.getInterfaceDescriptor())) {
            System.out.println("unavailable");
            return;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(INTERFACE);
            data.writeBoolean(false); // include the microphone
            data.writeString("com.android.shell");
            camera.transact(START_CAPTURING_TO_DISK, data, reply, 0);
            reply.readException();
            System.out.println("started=" + (reply.readInt() != 0));
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
