package cl.garces.galeriaclara;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Cleanup touches only app-owned trash files, not the public MediaStore or uncertain copies. */
public final class TrashWorker extends Worker {
    public TrashWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(Context context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "clara-trash-maintenance-v1", ExistingPeriodicWorkPolicy.KEEP,
            new PeriodicWorkRequest.Builder(TrashWorker.class, 12, TimeUnit.HOURS).build()
        );
    }

    static void scheduleExpiry(Context context, long expiresAt) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "clara-trash-expire-v1-" + expiresAt, ExistingWorkPolicy.KEEP,
            new OneTimeWorkRequest.Builder(TrashWorker.class)
                .setInitialDelay(Math.max(0L, expiresAt - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                .build()
        );
    }

    @NonNull
    @Override public Result doWork() {
        try {
            new TrashStore(getApplicationContext()).cleanupExpired();
            return Result.success();
        } catch (IOException | RuntimeException exception) {
            // Nothing is eligible merely because WorkManager ran; TrashStore checks wall time first.
            return Result.retry();
        }
    }
}
