package com.nutomic.syncthingandroid.service;

import android.app.job.JobParameters;
import android.app.job.JobService;
import androidx.annotation.RequiresApi;
// import android.util.Log;

import com.nutomic.syncthingandroid.util.JobUtils;

import static com.nutomic.syncthingandroid.service.RunConditionMonitor.EXTRA_BEGIN_ACTIVE_TIME_WINDOW;

/**
 * SyncTriggerJobService to be scheduled by the JobScheduler.
 * See {@link JobUtils#scheduleSyncTriggerServiceJob} for more details.
 */
public class SyncTriggerJobService extends JobService {
    private static final String TAG = "SyncTriggerJobService";

    @Override
    public boolean onStartJob(JobParameters params) {
        // Log.v(TAG, "onStartJob: Job fired.");
        // If Syncthing should start, forward this information to RunConditionMonitor,
        // otherwise Syncthing will stop.
        SyncthingService.onSyncTrigger(params.getExtras().getInt(EXTRA_BEGIN_ACTIVE_TIME_WINDOW, 0) == 1);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
