package ar.migue.chargerboot;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class CatalogUpdateJob extends JobService {
    private static final int JOB_ID=110042;
    private volatile Thread running;
    static void schedule(Context ctx){
        JobScheduler scheduler=(JobScheduler)ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if(scheduler==null)return;
        int days=CatalogStore.interval(ctx);
        if(days==0){scheduler.cancel(JOB_ID);return;}
        long period=days*CatalogStore.DAY;
        JobInfo existing=scheduler.getPendingJob(JOB_ID);
        if(existing!=null&&existing.isPeriodic()&&existing.getIntervalMillis()==period)return;
        JobInfo job=new JobInfo.Builder(JOB_ID,new ComponentName(ctx,CatalogUpdateJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(period).build();
        scheduler.schedule(job);
    }
    @Override public boolean onStartJob(JobParameters params){
        if(running!=null)return false;
        Thread t=new Thread(()->{
            Thread self=Thread.currentThread();
            try{CatalogStore.refresh(getApplicationContext(),false);}
            finally{if(running==self){running=null;jobFinished(params,false);}}
        },"uad-catalog-job");
        running=t;t.start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        Thread t=running;running=null;if(t!=null)t.interrupt();return true;
    }
}
