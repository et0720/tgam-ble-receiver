package com.tgam.receiver;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
 private static final UUID SERVICE=UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"), TX=UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"), CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
 private final Handler ui=new Handler(Looper.getMainLooper());
 private BluetoothAdapter adapter; private BluetoothGatt gatt; private BluetoothLeScanner scanner;
 private boolean scanning, ready, subscribing; private int mtu=23;
 private TextView status, stats, metrics, bands; private LinearLayout devices; private WaveView wave;
 private DongleControl control;
 private final Set<String> found=new HashSet<>();
 private long packets, samples, errors, lost, expected=-1, reordered, lastData;
 private Integer quality, attention, meditation; private int[] powers;
 private boolean dirty;
 private final Runnable timeout=()->{if(gatt!=null&&!ready) fail("连接或订阅超时，请重试");};
 private final Runnable stopScanTask=()->stopScan();
 private final Runnable refresh=new Runnable(){public void run(){
  if(dirty){dirty=false;stats.setText("有效帧 "+packets+"   RAW 点 "+samples+"\n异常帧 "+errors+"   缺失点 "+lost+"   乱序/重启 "+reordered);
   metrics.setText("信号质量  "+value(quality)+"    注意力  "+value(attention)+"    放松度  "+value(meditation));
   String[] names={"Delta","Theta","Low Alpha","High Alpha","Low Beta","High Beta","Low Gamma","Mid Gamma"};StringBuilder b=new StringBuilder();
   for(int i=0;i<8;i++)b.append(names[i]).append("   ").append(powers==null?"—":powers[i]).append(i%2==0?"        ":"\n");bands.setText(b.toString());wave.invalidate();
  }
  if(ready&&lastData>0&&SystemClock.elapsedRealtime()-lastData>3000)status.setText("已连接 · 暂未收到数据，请检查 TGAM 串口输入");
  ui.postDelayed(this,100);
 }};
 private String value(Integer x){return x==null?"—":String.valueOf(x);}
 private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
 private TextView text(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(Color.rgb(221,233,245));t.setPadding(0,dp(8),0,dp(8));return t;}
 private Button button(String s,View.OnClickListener l){Button b=new Button(this);b.setText(s);b.setOnClickListener(l);return b;}
 @Override public void onCreate(Bundle state){super.onCreate(state);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(Color.rgb(12,22,37));
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(32),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
  root.setOnApplyWindowInsetsListener((v,insets)->{root.setPadding(dp(20),insets.getSystemWindowInsetTop()+dp(16),dp(20),insets.getSystemWindowInsetBottom()+dp(20));return insets;});
  root.addView(text("TGAM / 脑电接收",26));root.addView(text("BLE 实时波形与指标 · CCITT-FALSE 校验",13));
  status=text("未连接 · 点击扫描设备",16);root.addView(status);
  LinearLayout actions=new LinearLayout(this);root.addView(actions);
  actions.addView(button("手机扫描 dongle",v->scan()),new LinearLayout.LayoutParams(0,dp(64),1));
  actions.addView(button("断开手机连接",v->{stopScan();disconnect();status.setText("已断开");}),new LinearLayout.LayoutParams(0,dp(64),1));
  devices=new LinearLayout(this);devices.setOrientation(1);root.addView(devices);
  control=new DongleControl(this,ui);root.addView(control);
  root.addView(text("RAW 波形 / 最近 1024 点",18));wave=new WaveView();root.addView(wave,new LinearLayout.LayoutParams(-1,dp(220)));
  stats=text("等待数据",14);root.addView(stats);metrics=text("信号质量 —    注意力 —    放松度 —",15);root.addView(metrics);
  root.addView(text("八频段功率 / 无符号 24 位",18));bands=text("等待指标包",14);root.addView(bands);
  root.addView(text("连接 TGAM_DUAL，自动订阅 NUS 通知。每包 32 点；数值为原始 RAW，不转换为微伏。指标缺项保留上次值。退到后台将断开连接。",12));
  BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);adapter=manager==null?null:manager.getAdapter();ui.post(refresh);
 }
 private boolean permissions(){if(Build.VERSION.SDK_INT>=31)return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
 private void scan(){
  if(!permissions()){requestPermissions(Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION},10);return;}
  if(adapter==null){status.setText("此设备不支持蓝牙");return;}
  if(!adapter.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),11);return;}
  if(Build.VERSION.SDK_INT<31){android.location.LocationManager lm=(android.location.LocationManager)getSystemService(LOCATION_SERVICE);if(!lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)&&!lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)){status.setText("Android 6–11 扫描 BLE 需要打开系统定位");startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));return;}}
  stopScan();disconnect();found.clear();devices.removeAllViews();scanner=adapter.getBluetoothLeScanner();
  if(scanner==null){status.setText("蓝牙扫描器不可用");return;}
  try{scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scanCallback);scanning=true;status.setText("正在扫描 NUS / TGAM 设备…");ui.postDelayed(stopScanTask,12000);}catch(SecurityException|IllegalStateException e){status.setText("扫描失败："+e.getMessage());}
 }
 private final ScanCallback scanCallback=new ScanCallback(){
  @Override public void onScanResult(int type,ScanResult r){ui.post(()->{
   if(!scanning)return;ScanRecord rec=r.getScanRecord();String name=rec==null?null:rec.getDeviceName();List<ParcelUuid> ids=rec==null?null:rec.getServiceUuids();
   if((name==null||!name.toUpperCase(Locale.ROOT).contains("TGAM"))&&(ids==null||!ids.contains(new ParcelUuid(SERVICE))))return;
   String address=r.getDevice().getAddress();if(!found.add(address))return;
   String label=(name==null?"NUS 设备":name)+"\n"+address+"  "+r.getRssi()+" dBm";
   devices.addView(button(label,v->connect(r.getDevice())));
  });}
  @Override public void onScanFailed(int code){ui.post(()->{scanning=false;status.setText("扫描失败，代码 "+code);});}
 };
 private void stopScan(){ui.removeCallbacks(stopScanTask);if(scanning&&scanner!=null){try{scanner.stopScan(scanCallback);}catch(SecurityException|IllegalStateException ignored){}}if(scanning)status.setText(found.isEmpty()?"未发现设备：确认固件已广播且手机蓝牙已开启":"扫描结束 · 点击设备连接");scanning=false;}
 private void resetData(){packets=samples=errors=lost=reordered=0;expected=-1;quality=attention=meditation=null;powers=null;wave.clear();dirty=true;}
 private void connect(BluetoothDevice d){stopScan();disconnect();resetData();status.setText("正在连接 "+d.getAddress());try{gatt=d.connectGatt(this,false,callback,BluetoothDevice.TRANSPORT_LE);ui.postDelayed(timeout,20000);}catch(SecurityException e){fail("蓝牙权限不足");}}
 private void disconnect(){ui.removeCallbacks(timeout);if(control!=null)control.reset();BluetoothGatt old=gatt;gatt=null;ready=false;subscribing=false;mtu=23;if(old!=null){try{old.disconnect();old.close();}catch(SecurityException ignored){}}}
 private void fail(String reason){disconnect();status.setText(reason);}
 private void subscribe(BluetoothGatt g){
  if(g!=gatt||subscribing||ready)return;
  if(mtu<77){fail("MTU="+mtu+"，不足 77，无法接收完整波形帧");return;}
  BluetoothGattService s=g.getService(SERVICE);BluetoothGattCharacteristic c=s==null?null:s.getCharacteristic(TX);
  BluetoothGattDescriptor d=c==null?null:c.getDescriptor(CCC);
  if(c==null||d==null||(c.getProperties()&BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0){fail("设备不提供 NUS 通知");return;}
  if(!g.setCharacteristicNotification(c,true)){fail("开启本地通知失败");return;}
  subscribing=true;d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!g.writeDescriptor(d))fail("写入通知订阅失败");
 }
 private final BluetoothGattCallback callback=new BluetoothGattCallback(){
  @Override public void onConnectionStateChange(BluetoothGatt g,int code,int state){ui.post(()->{
   if(g!=gatt)return;
   if(code!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){fail("连接已断开，状态 "+code);return;}
   if(state==BluetoothProfile.STATE_CONNECTED){status.setText("已连接 · 正在发现服务");g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);if(!g.discoverServices())fail("服务发现启动失败");}
  });}
  @Override public void onServicesDiscovered(BluetoothGatt g,int code){ui.post(()->{if(g!=gatt)return;if(code!=0){fail("服务发现失败 "+code);return;}status.setText("正在协商 MTU…");if(!g.requestMtu(247))fail("MTU 协商启动失败");});}
  @Override public void onMtuChanged(BluetoothGatt g,int size,int code){ui.post(()->{if(g!=gatt)return;if(code!=0){fail("MTU 协商失败 "+code);return;}mtu=size;subscribe(g);});}
  @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int code){ui.post(()->{if(g!=gatt||!CCC.equals(d.getUuid()))return;if(DongleControl.CONTROL.equals(d.getCharacteristic().getUuid())){control.descriptorWritten(g,code);return;}if(!TX.equals(d.getCharacteristic().getUuid()))return;if(code!=0){fail("通知订阅失败 "+code);return;}ready=true;subscribing=false;ui.removeCallbacks(timeout);lastData=SystemClock.elapsedRealtime();status.setText("接收已就绪 · MTU "+mtu);control.subscribe(g);});}
  @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int code){if(DongleControl.CONTROL.equals(c.getUuid()))ui.post(()->{if(g==gatt)control.written(g,code);});}
  @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){notification(g,c,c.getValue());}
  @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){notification(g,c,value);}
 };
 private void notification(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){
  if(TX.equals(c.getUuid()))receive(g,value);
  else if(DongleControl.CONTROL.equals(c.getUuid())){final byte[] copy=value==null?null:value.clone();ui.post(()->{if(g==gatt)control.receive(g,copy);});}
 }
 private void receive(BluetoothGatt g,byte[] value){final byte[] b=value==null?null:value.clone();ui.post(()->{
  if(g!=gatt)return;
  try{Protocol.Frame f=Protocol.decode(b);packets++;lastData=SystemClock.elapsedRealtime();
   if(f.raw!=null){if(expected>=0){long delta=(f.sequence-expected)&0xffffffffL;if(delta>0&&delta<0x80000000L)lost+=delta;else if(delta!=0)reordered++;}expected=(f.sequence+32)&0xffffffffL;samples+=32;wave.add(f.raw);}
   else{if(f.quality!=null)quality=f.quality;if(f.attention!=null)attention=f.attention;if(f.meditation!=null)meditation=f.meditation;if(f.powers!=null)powers=f.powers;}
   status.setText("正在接收 · MTU "+mtu);
  }catch(IllegalArgumentException e){errors++;status.setText("丢弃异常帧："+e.getMessage());}dirty=true;
 });}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] grants){super.onRequestPermissionsResult(r,p,grants);if(r==10){if(permissions())scan();else status.setText("需要蓝牙/扫描权限，请在系统设置中授权");}}
 @Override protected void onActivityResult(int r,int result,Intent data){super.onActivityResult(r,result,data);if(r==11&&result==RESULT_OK)scan();}
 @Override protected void onStop(){super.onStop();stopScan();if(gatt!=null){disconnect();status.setText("已离开前台，连接已断开");}}
 @Override protected void onDestroy(){stopScan();disconnect();ui.removeCallbacksAndMessages(null);super.onDestroy();}
 private final class WaveView extends View {
  private final short[] data=new short[1024];private int pos,count;private final Paint paint=new Paint(3);
  WaveView(){super(MainActivity.this);}
  void clear(){pos=count=0;invalidate();}
  void add(short[] values){for(short s:values){data[pos]=s;pos=(pos+1)%data.length;if(count<data.length)count++;}}
  @Override protected void onDraw(Canvas c){super.onDraw(c);int w=getWidth(),h=getHeight();c.drawColor(Color.rgb(17,34,52));paint.setStrokeWidth(dp(1));paint.setColor(Color.rgb(37,58,76));for(int i=1;i<8;i++)c.drawLine(w*i/8f,0,w*i/8f,h,paint);for(int i=1;i<4;i++)c.drawLine(0,h*i/4f,w,h*i/4f,paint);
   int scale=100;for(int i=0;i<count;i++)scale=Math.max(scale,Math.abs((int)data[(pos-count+i+1024)%1024]));
   paint.setColor(Color.rgb(87,221,191));paint.setTextSize(dp(11));c.drawText("±"+scale+" RAW / 自动缩放",dp(8),dp(17),paint);
   if(count<2)return;Path path=new Path();for(int i=0;i<count;i++){float x=i*w/1023f,y=h*.5f-data[(pos-count+i+1024)%1024]*(h*.40f/scale);if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
  }
 }
}
