package de.thenfold.android;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.CancellationSignal;

public final class MemoryRecapJob extends JobService {
    private CancellationSignal running;

    @Override
    public boolean onStartJob(JobParameters params) {
        CancellationSignal execution = new CancellationSignal();
        running = execution;
        MemoryRecapController.get(this).checkDue(execution, retry -> {
            if (running == execution) {
                running = null;
                jobFinished(params, retry);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (running == null) {
            return false;
        }
        running.cancel();
        running = null;
        return true;
    }
}
