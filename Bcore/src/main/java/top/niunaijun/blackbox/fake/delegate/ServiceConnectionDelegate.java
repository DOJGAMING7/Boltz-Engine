package top.niunaijun.blackbox.fake.delegate;

import android.app.IBinderSession;
import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.Intent;
import android.os.IBinder;
import android.os.RemoteException;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import black.android.app.BRIServiceConnectionO;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class ServiceConnectionDelegate extends IServiceConnection.Stub {
    private static final Map<IBinder, ServiceConnectionDelegate> sServiceConnectDelegate = new HashMap<>();
    private final IServiceConnection mConn;
    private final ComponentName mComponentName;

    private ServiceConnectionDelegate(IServiceConnection mConn, ComponentName targetComponent) {
        this.mConn = mConn;
        this.mComponentName = targetComponent;
    }

    public static ServiceConnectionDelegate getDelegate(IBinder iBinder) {
        return sServiceConnectDelegate.get(iBinder);
    }

    public static IServiceConnection createProxy(IServiceConnection base, Intent intent) {
        final IBinder iBinder = base.asBinder();
        ServiceConnectionDelegate delegate = sServiceConnectDelegate.get(iBinder);
        if (delegate == null) {
            try {
                iBinder.linkToDeath(new IBinder.DeathRecipient() {
                    @Override
                    public void binderDied() {
                        sServiceConnectDelegate.remove(iBinder);
                        iBinder.unlinkToDeath(this, 0);
                    }
                }, 0);
            } catch (RemoteException e) {
                e.printStackTrace();
            }
            delegate = new ServiceConnectionDelegate(base, intent.getComponent());
            sServiceConnectDelegate.put(iBinder, delegate);
        }
        return delegate;
    }

    @Override
    public void connected(ComponentName name, IBinder service) throws RemoteException {
        connected(name, service, false);
    }

    /**
     * Android 15+ / Android 17 framework signature:
     * connected(ComponentName, IBinder, IBinderSession, boolean).
     * The framework IServiceConnection$Stub.onTransact dispatches to this
     * method on new Android versions. Without it, calls fail with
     * AbstractMethodError as soon as a guest app binds a service.
     * (No @Override: the compile-time bundled AIDL stub only declares the
     * old 2-arg method, but at runtime the bootclasspath Stub is used.)
     */
    public void connected(ComponentName name, IBinder service, IBinderSession session, boolean dead)
            throws RemoteException {
        if (invokeFrameworkConnected(service, session, dead)) {
            return;
        }
        connected(name, service, dead);
    }

    public void connected(ComponentName name, IBinder service, boolean dead) throws RemoteException {
        if (invokeFrameworkConnected(service, null, dead)) {
            return;
        }
        if (BuildCompat.isOreo()) {
            try {
                BRIServiceConnectionO.get(mConn).connected(mComponentName, service, dead);
                return;
            } catch (Throwable ignored) {
                // Newer framework: fall through to the 2-arg call below.
            }
        }
        try {
            mConn.connected(name, service);
        } catch (Throwable ignored) {
            // Newer framework removed the 2-arg method; reflective call above
            // is the supported path. Never crash the guest for this.
        }
    }

    private boolean invokeFrameworkConnected(IBinder service, IBinderSession session, boolean dead) {
        try {
            Method method = null;
            try {
                method = mConn.getClass().getMethod("connected",
                        ComponentName.class, IBinder.class, IBinderSession.class, boolean.class);
            } catch (NoSuchMethodException ignored) {
                for (Method candidate : mConn.getClass().getMethods()) {
                    if ("connected".equals(candidate.getName())
                            && candidate.getParameterTypes().length == 4) {
                        method = candidate;
                        break;
                    }
                }
            }
            if (method == null) {
                return false;
            }
            method.setAccessible(true);
            method.invoke(mConn, mComponentName, service, session, dead);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
