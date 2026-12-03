package pt.ha.gpstracker;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.*;
import android.location.Location;
import android.os.*;
import com.google.android.gms.location.*;
import com.google.android.gms.tasks.CancellationTokenSource;
import org.json.JSONObject;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class TrackingService extends Service {
    static final String START = "pt.ha.gpstracker.START";
    static final String STOP = "pt.ha.gpstracker.STOP";
    static final String NOW = "pt.ha.gpstracker.NOW";
    static volatile boolean running = false;
    private static final String CHANNEL = "gps_tracker_location";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private FusedLocationProviderClient locationClient;
    private CancellationTokenSource cancellation;
    private SecureConfig settings;
    private volatile boolean active;
    private boolean busy, forcedPending, armed, batteryRegistered;
    private int battery=-1, quietSamples=0;
    private boolean charging;
    private Location previous;
    private EcoPolicy.Motion motion=EcoPolicy.Motion.UNKNOWN;
    private SensorManager sensors;
    private Sensor motionSensor;
    private int failures=0;
    private long nextNetwork=0;
    private final Runnable periodic = () -> collect(false);
    private final TriggerEventListener trigger = new TriggerEventListener() {
        @Override public void onTrigger(TriggerEvent event) {
            handler.post(() -> {
                armed=false;
                if (!active) return;
                motion=EcoPolicy.Motion.WALK;
                quietSamples=0;
                if (battery >= 0 && battery < 20 && !charging) return;
                collect(false);
            });
        }
    };
    private final BroadcastReceiver batteryReceiver=new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            boolean oldCharging=charging, oldLow=battery>=0 && battery<20;
            int level=i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale=i.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            battery=level>=0 && scale>0 ? Math.round(100f*level/scale) : -1;
            charging=i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
            if(active && (oldCharging!=charging || oldLow!=(battery>=0 && battery<20))) {
                if (!busy) collect(false);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        locationClient=LocationServices.getFusedLocationProviderClient(this);
        sensors=(SensorManager)getSystemService(SENSOR_SERVICE);
        motionSensor=sensors==null ? null : sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Localização SMART ECO",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        String action=intent==null ? "" : intent.getAction();
        if(STOP.equals(action)){ status("Parado pelo utilizador."); stopSelf(); return START_NOT_STICKY; }
        if(NOW.equals(action) && active){ collect(true); return START_NOT_STICKY; }
        if(!START.equals(action) || active) return START_NOT_STICKY;
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED &&
           checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            status("Permissão de localização em falta."); stopSelf(); return START_NOT_STICKY;
        }
        try {
            settings=SecureConfig.load(this); settings.validate();
            if(Build.VERSION.SDK_INT>=29) startForeground(31,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(31,notification());
            registerReceiver(batteryReceiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); batteryRegistered=true;
            active=true; running=true;
            collect(false);
        } catch(Exception e){ status("Falha ao iniciar: "+e.getClass().getSimpleName()); stopSelf(); }
        return START_NOT_STICKY;
    }
    private EcoPolicy.Plan plan(){ return EcoPolicy.choose(motion,battery,charging,settings.minutes); }
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,TrackingService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_location)
            .setContentTitle("GPS Tracker HA • SMART ECO").setContentText(plan().label)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(new Notification.Action.Builder(R.drawable.ic_location,"Parar",stop).build()).build();
    }
    private void armMotion(){
        if(motionSensor==null || sensors==null) return;
        boolean want=active && !charging && motion==EcoPolicy.Motion.STILL && !(battery>=0 && battery<20);
        try {
            if(want && !armed) armed=sensors.requestTriggerSensor(trigger,motionSensor);
            else if(!want && armed){ sensors.cancelTriggerSensor(trigger,motionSensor); armed=false; }
        } catch(RuntimeException ignored){ armed=false; }
    }
    private void finish(){
        busy=false;
        if(!active) return;
        armMotion();
        getSystemService(NotificationManager.class).notify(31,notification());
        handler.removeCallbacks(periodic);
        if(forcedPending){ forcedPending=false; handler.post(() -> collect(true)); }
        else handler.postDelayed(periodic,plan().intervalMs);
    }
    private void collect(boolean force){
        if(!active) return;
        if(busy){ if(force) forcedPending=true; return; }
        handler.removeCallbacks(periodic);
        busy=true;
        EcoPolicy.Plan p=plan();
        boolean high=force || p.highAccuracy || (previous==null && !(battery>=0 && battery<20));
        cancellation=new CancellationTokenSource();
        status(p.label+" • "+(high?"alta precisão":"baixo consumo")+" • a obter localização");
        try {
            CurrentLocationRequest req=new CurrentLocationRequest.Builder()
                .setPriority(high?Priority.PRIORITY_HIGH_ACCURACY:Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                .setMaxUpdateAgeMillis(high?10000:30000).setDurationMillis(high?15000:10000).build();
            locationClient.getCurrentLocation(req,cancellation.getToken())
                .addOnSuccessListener(fix -> {
                    if(!active){ busy=false; return; }
                    if(fix==null){ status("Sem localização recente. Próxima tentativa: "+plan().label); finish(); return; }
                    long age=(SystemClock.elapsedRealtimeNanos()-fix.getElapsedRealtimeNanos())/1000000L;
                    if(age>60000 || age < -1000){ status("Localização antiga; ignorada."); finish(); return; }
                    classify(fix); transmit(fix,force);
                })
                .addOnFailureListener(e -> { if(active){status("Erro GPS: "+e.getClass().getSimpleName()); finish();} })
                .addOnCanceledListener(() -> { if(active) finish(); });
        } catch(Exception e){ status("Erro GPS: "+e.getClass().getSimpleName()); finish(); }
    }
    private void classify(Location fix){
        boolean comparable=previous!=null && previous.hasAccuracy() && fix.hasAccuracy() &&
            previous.getAccuracy()<=80 && fix.getAccuracy()<=80 &&
            fix.getElapsedRealtimeNanos()>previous.getElapsedRealtimeNanos();
        float distance=comparable?previous.distanceTo(fix):0f;
        float uncertainty=comparable?previous.getAccuracy()+fix.getAccuracy():0f;
        boolean speed=fix.hasSpeed() && fix.hasAccuracy() && fix.getAccuracy()<=80 &&
            (!fix.hasSpeedAccuracy() || fix.getSpeedAccuracyMetersPerSecond()<=1.5f);
        if(comparable && distance<=Math.max(25f,uncertainty) && (!speed || fix.getSpeed()<0.8f)) quietSamples++;
        else quietSamples=0;
        motion=EcoPolicy.classify(speed,fix.getSpeed(),comparable,distance,uncertainty,quietSamples);
        previous=new Location(fix);
    }
    private void transmit(Location fix,boolean force){
        final String profile=plan().label;
        final int batterySnapshot=battery;
        network.execute(() -> {
            try {
                if(!active) return;
                if(!force && SystemClock.elapsedRealtime()<nextNetwork){
                    status(profile+" • rede em espera (poupança de bateria)"); return;
                }
                JSONObject j=new JSONObject();
                j.put("device",settings.device);
                j.put("latitude",fix.getLatitude()); j.put("longitude",fix.getLongitude());
                j.put("lat",fix.getLatitude()); j.put("lng",fix.getLongitude());
                if(fix.hasAccuracy()){ j.put("gps_accuracy",fix.getAccuracy()); j.put("accuracy_m",fix.getAccuracy()); }
                if(fix.hasSpeed()) j.put("speed_m_s",fix.getSpeed());
                if(fix.hasAltitude()) j.put("altitude_m",fix.getAltitude());
                j.put("timestamp",Instant.ofEpochMilli(fix.getTime()).toString());
                j.put("provider",fix.getProvider()==null?"fused":fix.getProvider());
                j.put("eco_profile",profile);
                if(batterySnapshot>=0) j.put("battery_pct",batterySnapshot);
                HttpURLConnection conn=(HttpURLConnection)new URL(settings.endpoint).openConnection();
                try {
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(10000); conn.setReadTimeout(10000);
                    conn.setRequestMethod("POST"); conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
                    conn.setDoOutput(true);
                    byte[] data=j.toString().getBytes(StandardCharsets.UTF_8);
                    conn.setFixedLengthStreamingMode(data.length);
                    try(OutputStream os=conn.getOutputStream()){ os.write(data); }
                    int response=conn.getResponseCode();
                    if(response<200 || response>=300) throw new IOException("HTTP "+response);
                } finally { conn.disconnect(); }
                failures=0; nextNetwork=0;
                status(profile+" • enviado ✓ "+String.format(Locale.US,"%.6f, %.6f",fix.getLatitude(),fix.getLongitude()));
            } catch(Exception e){
                failures=Math.min(6,failures+1);
                nextNetwork=SystemClock.elapsedRealtime()+Math.min(900000L,30000L*(1L<<(failures-1)));
                status(profile+" • falha de envio ("+e.getClass().getSimpleName()+") • nova tentativa com espera progressiva");
            } finally { handler.post(this::finish); }
        });
    }
    private void status(String msg){
        String now=new SimpleDateFormat("dd/MM/yyyy HH:mm:ss",Locale.forLanguageTag("pt-PT")).format(new Date());
        getSharedPreferences("runtime",MODE_PRIVATE).edit().putString("status","["+now+"] "+msg).apply();
    }
    @Override public void onDestroy(){
        active=false; running=false; handler.removeCallbacksAndMessages(null);
        if(cancellation!=null) cancellation.cancel();
        if(armed && sensors!=null) sensors.cancelTriggerSensor(trigger,motionSensor);
        if(batteryRegistered) unregisterReceiver(batteryReceiver);
        network.shutdownNow(); stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
