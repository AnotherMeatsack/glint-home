package dev.glint.launcher;

import android.accounts.Account;
import android.app.Service;
import android.content.*;
import android.os.*;

/**
 * Lets calendar apps' refresh (Samsung Calendar's pull-down, Settings › Accounts › Sync now) reach Glint's iCloud sync.
 * Android routes those requests through the sync framework; Glint does the actual work on its own schedule.
 */
public class ICloudSyncAdapter extends Service {
  Adapter adapter;
  @Override public void onCreate(){super.onCreate();adapter=new Adapter(getApplicationContext());}
  @Override public IBinder onBind(Intent intent){return adapter.getSyncAdapterBinder();}

  static final class Adapter extends AbstractThreadedSyncAdapter {
    Adapter(Context c){super(c,true,false);}
    @Override public void onPerformSync(Account account,Bundle extras,String authority,ContentProviderClient provider,SyncResult result){
      if(!account.name.equals(ICloudSync.account(getContext())))return;
      ICloudSync.Result r=ICloudSync.syncNow(getContext(),extras.getBoolean(ContentResolver.SYNC_EXTRAS_MANUAL));
      if(r.auth)result.stats.numAuthExceptions++;else if(!r.ok)result.stats.numIoExceptions++;
    }
    @Override public void onSyncCanceled(){ICloudSync.cancelled=true;Http.cancelAll();}
  }
}
