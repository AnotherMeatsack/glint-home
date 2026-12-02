package dev.glint.launcher;

import android.accounts.*;
import android.app.Service;
import android.content.*;
import android.os.*;

/**
 * The minimal authenticator Android requires before an app can own an account. Glint's "iCloud (Glint)" account
 * exists only so its calendars belong to something: it issues no tokens, and "Add account" in Settings simply opens
 * Glint's iCloud sheet. Removing the account in Settings removes its calendars; uninstalling Glint does the same.
 */
public class ICloudAuthenticator extends Service {
  Authenticator authenticator;
  @Override public void onCreate(){super.onCreate();authenticator=new Authenticator(this);}
  @Override public IBinder onBind(Intent intent){return authenticator.getIBinder();}

  static final class Authenticator extends AbstractAccountAuthenticator {
    final Context c;
    Authenticator(Context c){super(c);this.c=c;}
    @Override public Bundle addAccount(AccountAuthenticatorResponse r,String type,String tokenType,String[] features,Bundle options){
      Bundle b=new Bundle();
      b.putParcelable(AccountManager.KEY_INTENT,new Intent(c,HomeActivity.class).setAction("dev.glint.launcher.action.ICLOUD").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      return b;
    }
    @Override public Bundle editProperties(AccountAuthenticatorResponse r,String type){return null;}
    @Override public Bundle confirmCredentials(AccountAuthenticatorResponse r,Account a,Bundle options){return null;}
    @Override public Bundle getAuthToken(AccountAuthenticatorResponse r,Account a,String tokenType,Bundle options){
      Bundle b=new Bundle();b.putInt(AccountManager.KEY_ERROR_CODE,AccountManager.ERROR_CODE_UNSUPPORTED_OPERATION);b.putString(AccountManager.KEY_ERROR_MESSAGE,"Glint issues no tokens");return b;
    }
    @Override public String getAuthTokenLabel(String tokenType){return null;}
    @Override public Bundle updateCredentials(AccountAuthenticatorResponse r,Account a,String tokenType,Bundle options){return null;}
    /** Removing the account in Settings › Accounts also forgets the stored password and stops the sync. */
    @Override public Bundle getAccountRemovalAllowed(AccountAuthenticatorResponse r,Account a){
      if(a.name.equals(ICloudSync.account(c)))ICloudSync.forget(c);
      Bundle b=new Bundle();b.putBoolean(AccountManager.KEY_BOOLEAN_RESULT,true);return b;
    }
    @Override public Bundle hasFeatures(AccountAuthenticatorResponse r,Account a,String[] features){Bundle b=new Bundle();b.putBoolean(AccountManager.KEY_BOOLEAN_RESULT,false);return b;}
  }
}
