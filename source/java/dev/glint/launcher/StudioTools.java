package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.*;
import java.util.*;

/** On-set tools carried over from Glint 4 (exposure, horizon, slate, checklist, notes, devices, discover). */
final class StudioTools {
  final Activity a;final SharedPreferences prefs;final ArrayList<Dialog> dialogs;
  SensorManager sensors;SensorEventListener listener;
  final int WHITE=Glint.INK,MUTED=Glint.INK2,LILAC=0xFFFFC27A;
  StudioTools(Activity a,ArrayList<Dialog> dialogs){this.a=a;this.dialogs=dialogs;prefs=a.getSharedPreferences("studio",0);}
  int d(float v){return Glint.dp(a,v);}
  TextView text(String s,int size,int color){return Glint.text(a,s,size,430,color);}
  TextView title(String s,int size){return Glint.text(a,s,size,640,WHITE);}
  LinearLayout col(){LinearLayout l=new LinearLayout(a);l.setOrientation(1);return l;}
  void space(LinearLayout l,int n){l.addView(new View(a),new LinearLayout.LayoutParams(1,d(n)));}
  class StudioDialogBuilder extends AlertDialog.Builder{StudioDialogBuilder(Context c){super(c);}@Override public AlertDialog create(){dialogs.removeIf(x->!x.isShowing());AlertDialog dialog=super.create();dialogs.add(dialog);return dialog;}}
  void launch(String p){Intent i=a.getPackageManager().getLaunchIntentForPackage(p);if(i==null){Toast.makeText(a,"App is unavailable in this profile",0).show();return;}try{a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){Toast.makeText(a,"App could not be opened",0).show();}}
  void startActivity(Intent i){try{a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){Toast.makeText(a,"Could not open",0).show();}}
  LinearLayout panel(String title){LinearLayout l=col();l.setPadding(d(22),d(12),d(22),d(8));return l;}
  EditText input(LinearLayout l,String hint,String value,int type){l.addView(text(hint,12,MUTED));EditText e=new EditText(a);Glint.style(e,17,450,WHITE);e.setText(value);e.setInputType(type);l.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
  void exposure() {
    LinearLayout l = panel("");
    EditText fps = input(l, "Frame rate", prefs.getString("fps", "23.976"), 8194),
             angle = input(l, "Shutter angle (degrees)", "180", 8194),
             nd = input(l, "ND strength (stops)", "3", 8194),
             rate = input(l, "Video bitrate (Mbps)", "400", 8194),
             mins = input(l, "Recording time (minutes)", "30", 8194);
    TextView answer = text("", 16, LILAC);
    space(l, 12);
    l.addView(answer);
    Runnable calc = () -> {
      try {
        double f = Double.parseDouble(fps.getText().toString()),
               a = Double.parseDouble(angle.getText().toString()),
               n = Double.parseDouble(nd.getText().toString()),
               r = Double.parseDouble(rate.getText().toString()),
               m = Double.parseDouble(mins.getText().toString());
        if (!Double.isFinite(f) || !Double.isFinite(a) || !Double.isFinite(n) || !Double.isFinite(r)
            || !Double.isFinite(m) || f <= 0 || a <= 0 || a > 360 || r <= 0 || m < 0 || n < 0
            || n > 24)
          throw new Exception();
        double shutter = 360 * f / a;
        answer.setText(String.format(Locale.US,
            "Shutter: 1/%.1f s\nND: %.0f× light reduction\nStorage: %.1f GB (decimal)\nSlow motion "
                + "to 23.976: %.1f%%",
            shutter, Math.pow(2, n), r * m * 60 / 8000, 23.976 / f * 100));
        double free =
            new android.os.StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes()
            / 1e9;
        double availableMinutes = free * 0.9 * 8000 / (r * 60);
        answer.append(String.format(Locale.US,
            "\nPhone free: %.1f GB\nAbout %.1f min at this bitrate, leaving 10%% free.", free,
            availableMinutes));
        prefs.edit().putString("fps", fps.getText().toString()).apply();
      } catch (Exception e) {
        answer.setText("Enter valid positive numbers; angle ≤ 360°.");
      }
    };
    for (EditText e : new EditText[] {fps, angle, nd, rate, mins})
      e.addTextChangedListener(new TextWatcher() {
        public void beforeTextChanged(CharSequence s, int a, int c, int f) {}
        public void onTextChanged(CharSequence s, int a, int b, int c) {
          calc.run();
        }
        public void afterTextChanged(Editable e) {}
      });
    calc.run();
    ScrollView exposureScroll = new BounceScroll(a);
    exposureScroll.addView(l);
    new StudioDialogBuilder(a)
        .setTitle("Exposure desk")
        .setView(exposureScroll)
        .setPositiveButton("Done", null)
        .show();
  }
  void checklist() {
    String[] items = {"Clean every lens", "Confirm frame rate and shutter",
        "Check white balance and exposure", "Check RAW / log / codec settings",
        "Check battery and available space", "Record and play back a sound check",
        "Capture room tone and safety takes", "Verify copies before clearing cards"};
    LinearLayout l = panel("");
    for (int j = 0; j < items.length; j++) {
      final int k = j;
      CheckBox c = new CheckBox(a);
      c.setText(items[j]);
      c.setTextColor(WHITE);
      c.setChecked(prefs.getBoolean("check" + j, false));
      c.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean("check" + k, on).apply());
      l.addView(c);
    }
    new StudioDialogBuilder(a)
        .setTitle("Before you roll")
        .setView(l)
        .setPositiveButton("Done", null)
        .setNeutralButton("Reset",
            (a, b) -> {
              for (int j = 0; j < items.length; j++) prefs.edit().remove("check" + j).apply();
              checklist();
            })
        .show();
  }
  void notes() {
    LinearLayout l = panel("");
    EditText e = input(l, "Shot ideas, locations, reminders", prefs.getString("notes", ""),
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    e.setMinLines(8);
    e.setGravity(Gravity.TOP);
    e.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int c, int f) {}
      public void onTextChanged(CharSequence s, int a, int b, int c) {
        prefs.edit().putString("notes", s.toString()).apply();
      }
      public void afterTextChanged(Editable e) {}
    });
    new StudioDialogBuilder(a)
        .setTitle("Field notes")
        .setView(l)
        .setPositiveButton("Done", null)
        .setNeutralButton("Share",
            (a, b) -> {
              Intent i = new Intent(Intent.ACTION_SEND)
                             .setType("text/plain")
                             .putExtra(Intent.EXTRA_TEXT, e.getText().toString());
              startActivity(Intent.createChooser(i, "Share notes"));
            })
        .show();
  }
  void continuity() {
    String[] labels = {"Buddy · AI agents on Android", "AndroidHarness · on-phone development", "Droid · phone AI assistant", "AI Edge Gallery · local models", "Phosphor · creative camera", "VoxScribe · offline voice typing", "Pocket LLM · local AI", "Phone Link · Mac companion", "LocalSend · send originals", "AirSync · Mac connection",
        "LibrePods · AirPods controls", "Apple Music", "Apple TV Remote",
        "USB connection settings"};
    String[] pkg = {"org.localsend.localsend_app", "com.sameerasw.airsync",
        "me.kavishdevar.librepods", "com.apple.android.music", "com.rose.appletvremote"};
    new StudioDialogBuilder(a)
        .setTitle("Your devices, together")
        .setItems(labels,
            (a, b) -> {
              if (b < 5)
                launch(pkg[b]);
              else
                startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
            })
        .setNegativeButton("Done", null)
        .show();
  }
  void level() {
    sensors = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
    Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    LinearLayout l = panel("");
    TextView reading = title("Hold phone upright", 32);
    reading.setGravity(Gravity.CENTER);
    reading.setPadding(0, d(35), 0, d(35));
    l.addView(reading);
    l.addView(text(
        "Roll angle relative to upright. Use a physical level for critical alignment.", 13, MUTED));
    if (s != null) {
      listener = new SensorEventListener() {
        public void onAccuracyChanged(Sensor s, int a) {}
        public void onSensorChanged(SensorEvent e) {
          double roll = Math.toDegrees(Math.atan2(e.values[0], e.values[1]));
          reading.setText(String.format(Locale.US, "%+.1f°", roll));
          reading.setTextColor(Math.abs(roll) < 1 ? 0xff91e5c3 : WHITE);
        }
      };
      sensors.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI);
    }
    AlertDialog dialog = new StudioDialogBuilder(a)
                             .setTitle("Horizon")
                             .setView(l)
                             .setPositiveButton("Done", null)
                             .create();
    dialog.setOnDismissListener(v -> stopSensors());
    dialog.show();
  }
  void stopSensors() {
    if (sensors != null && listener != null) {
      sensors.unregisterListener(listener);
      listener = null;
    }
  }
  void slate() {
    LinearLayout l = panel("");
    EditText project = input(l, "Project", prefs.getString("project", "ROSE STUDIO"), 1),
             scene = input(l, "Scene", prefs.getString("scene", "01"), 1),
             take = input(l, "Take", prefs.getString("take", "1"), 2);
    new StudioDialogBuilder(a)
        .setTitle("Digital slate")
        .setView(l)
        .setPositiveButton("Show slate",
            (a, b) -> {
              prefs.edit()
                  .putString("project", project.getText().toString())
                  .putString("scene", scene.getText().toString())
                  .putString("take", take.getText().toString())
                  .apply();
              Dialog board =
                  new Dialog(StudioTools.this.a, android.R.style.Theme_Material_NoActionBar_Fullscreen);
              LinearLayout c = col();
              c.setBackgroundColor(Color.WHITE);
              c.setPadding(d(25), d(60), d(25), d(40));
              TextView t = text(project.getText() + "\n\nSCENE  " + scene.getText() + "\nTAKE     "
                      + take.getText() + "\n\n"
                      + new SimpleDateFormat("yyyy-MM-dd • HH:mm:ss", Locale.US).format(new Date()),
                  36, Color.BLACK);
              t.setTypeface(null, 1);
              c.addView(t, new LinearLayout.LayoutParams(-1, 0, 1));
              TextView clap = text("TAP TO MARK", 24, Color.BLACK);
              c.addView(clap);
              c.setOnClickListener(v -> {
                c.setBackgroundColor(Color.BLACK);
                t.setTextColor(Color.WHITE);
                clap.setTextColor(Color.WHITE);
                clap.setText("MARKED · TAP TO CLOSE");
                c.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                c.setOnClickListener(w -> board.dismiss());
              });
              board.setContentView(c);
              board.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
              dialogs.add(board);
              board.show();
            })
        .setNegativeButton("Cancel", null)
        .show();
  }
  void discover() {
    String[] labels = {"Buddy · AI agents on Android", "AndroidHarness · on-phone development", "Droid · phone AI assistant", "AI Edge Gallery · local models", "Phosphor · creative camera", "VoxScribe · offline voice typing", "Pocket LLM · local AI", "Phone Link · Mac companion", "LocalSend · cross-platform file transfer",
        "AirSync · Android and Mac continuity", "Image Toolbox · image processing",
        "ASoftware iOS · experimental iOS in an app", "LibrePods · advanced AirPods features",
        "CAPod · AirPods companion", "Obtainium · updates direct from GitHub",
        "Tap, Tap · back-of-phone gestures", "Aves · photo metadata explorer",
        "NearDrop · Quick Share on Mac", "Gyroflow · gyro-based video stabilization",
        "LosslessCut · fast video trimming", "Immich · self-hosted photo library",
        "scrcpy · Android display and control"};
    String[] repos = {"ghorbelhamdi/buddy-android", "Sanuu7/AndroidHarness", "AlexanderDetkov/droid", "google-ai-edge/gallery", "pshycodr/phosphor-cam", "ahmedhmam1994/voxscribe-ai-voice-dictation", "dineshsoudagar/local-llms-on-android", "nnnlog/phone-link", "localsend/localsend", "sameerasw/airsync-mac", "T8RIN/ImageToolbox",
        "alpersamur3/asoft-ios-android", "librepods-org/librepods", "d4rken-org/capod",
        "ImranR98/Obtainium", "KieronQuinn/TapTap", "deckerst/aves", "grishka/NearDrop",
        "gyroflow/gyroflow", "mifi/lossless-cut", "immich-app/immich", "Genymobile/scrcpy"};
    new StudioDialogBuilder(a)
        .setTitle("Discover apps")
        .setItems(labels,
            (a, b)
                -> startActivity(
                    new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + repos[b]))))
        .setNegativeButton("Done", null)
        .show();
  }
}
