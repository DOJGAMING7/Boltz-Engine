package android.app;

import android.os.IInterface;

/**
 * Compile-time stub for the hidden framework type used by the Android 15+
 * IServiceConnection.connected(...) signature:
 *   connected(ComponentName, IBinder, IBinderSession, boolean)
 * At runtime the bootclasspath class of the same name is used.
 */
public interface IBinderSession extends IInterface {
}
