package com.kalender.falak;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class FalakWidgetJobService extends JobService {

    public static final int JOB_ID = 3001;

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context appCtx = getApplicationContext();
        FalakWidgetProvider.runInBackground(() -> {
            try {
                FalakWidgetProvider.updateAllWidgets(appCtx);
            } catch (Throwable ignored) {
            } finally {
                try {
                    jobFinished(params, false);
                } catch (Throwable ignored) {
                }
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }

    public static void scheduleWatchdog(Context context) {
        try {
            if (context == null) return;
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (js.getPendingJob(JOB_ID) != null) return;
            ComponentName cn = new ComponentName(context, FalakWidgetJobService.class);
            JobInfo info = new JobInfo.Builder(JOB_ID, cn)
                    .setPeriodic(15 * 60_000L)
                    .setPersisted(true)
                    .build();
            js.schedule(info);
        } catch (Throwable ignored) {
        }
    }

    public static void cancelWatchdog(Context context) {
        try {
            if (context == null) return;
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Throwable ignored) {
        }
    }
}
