package dev.craftxr.launcher;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.craftxr.core.Log;
import dev.craftxr.core.net.Transport;
import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.auth.AccountStore;
import dev.craftxr.minecraft.auth.AuthException;
import dev.craftxr.minecraft.auth.DeviceCode;
import dev.craftxr.minecraft.auth.MicrosoftAuth;

/** App-wide account state: sign-in flow, silent refresh, sign-out. Callbacks on the main thread. */
public final class Accounts {
    private static final String TAG = "Accounts";

    public interface Observer { void onAccountChanged(Account account); }

    public interface SignInCallbacks {
        void onCode(DeviceCode code);
        void onSignedIn(Account account);
        void onError(Throwable error);
    }

    public interface Result<T> {
        void ok(T value);
        void error(Throwable t);
    }

    private final MicrosoftAuth auth;
    private final AccountStore store;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "craftxr-auth");
        t.setDaemon(true);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Observer> observers = new CopyOnWriteArrayList<>();
    private volatile Account current;

    Accounts(Transport http, File accountFile) {
        this.auth = new MicrosoftAuth(http, BuildConfig.MSA_CLIENT_ID);
        this.store = new AccountStore(accountFile, new KeystoreCipher());
        this.current = store.load();
    }

    public boolean isConfigured() { return auth.isConfigured(); }
    public Account current() { return current; }

    public void addObserver(Observer o) { observers.addIfAbsent(o); }
    public void removeObserver(Observer o) { observers.remove(o); }

    /** Starts device-code sign-in. Set {@code cancel} to stop polling. */
    public void signIn(AtomicBoolean cancel, SignInCallbacks cb) {
        worker.execute(() -> {
            try {
                DeviceCode code = auth.startDeviceCode();
                main.post(() -> cb.onCode(code));
                Account a = auth.awaitDeviceCode(code, cancel::get);
                store.save(a);
                set(a);
                main.post(() -> cb.onSignedIn(a));
            } catch (Throwable t) {
                if (!(t instanceof AuthException && ((AuthException) t).kind == AuthException.Kind.CANCELLED)) {
                    Log.w(TAG, "Sign-in failed", t);
                }
                main.post(() -> cb.onError(t));
            }
        });
    }

    /** Returns an account with a valid Minecraft token, refreshing silently if needed. */
    public void ensureFresh(Result<Account> cb) {
        Account a = current;
        if (a == null) {
            main.post(() -> cb.error(new AuthException(AuthException.Kind.SESSION_EXPIRED, "Sign in required",
                    "Sign in with the Microsoft account that owns Minecraft: Java Edition.")));
            return;
        }
        if (a.mcTokenValid(System.currentTimeMillis())) {
            main.post(() -> cb.ok(a));
            return;
        }
        worker.execute(() -> {
            try {
                Account fresh = auth.refresh(a);
                store.save(fresh);
                set(fresh);
                main.post(() -> cb.ok(fresh));
            } catch (AuthException e) {
                if (e.kind == AuthException.Kind.SESSION_EXPIRED) signOut();
                main.post(() -> cb.error(e));
            } catch (IOException | RuntimeException e) {
                main.post(() -> cb.error(e));
            }
        });
    }

    public void signOut() {
        store.clear();
        set(null);
        Log.i(TAG, "Signed out");
    }

    private void set(Account a) {
        current = a;
        main.post(() -> {
            for (Observer o : observers) o.onAccountChanged(a);
        });
    }
}
