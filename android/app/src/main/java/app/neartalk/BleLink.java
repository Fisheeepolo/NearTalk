package app.neartalk;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;
import java.util.*;

/** One foreground BLE session. All state transitions are confined to the main thread. */
@SuppressWarnings("deprecation")
@SuppressLint("MissingPermission") // MainActivity requests permissions before opening this object.
final class BleLink implements ChatLink, Conversation.Events {
    enum Stage { START, WAIT, LOOK, CONNECT, DISCOVER, SUBSCRIBE, VERIFY, CLOSING }
    enum Problem { OFF, PERMISSION, ADVERTISE, SCAN, CONNECT, GATT, VERIFY, TIMEOUT, EXPIRED, LOST, LEFT, ACK, CAMERA, LOCATION, NO_BLE, CANCELLED }
    interface Screen {
        void stage(Stage stage);
        void invite(String code);
        void ready(String language,long elapsed,boolean host);
        boolean canTranslate(String source,String target);
        boolean canUseOpus(String source,String target);
        void incoming(int id,String message);
        void translation(int id,String value,boolean opus);
        void backup(int id);
        void receipt(int id);
        void ended(Problem error,int status);
    }
    private final Context context;
    private final Screen ui;
    private final String language;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final BluetoothManager manager;
    private final BluetoothAdapter adapter;
    private final ArrayDeque<byte[]> queue=new ArrayDeque<>();
    private final Map<UUID,ScanResult> nearby=new LinkedHashMap<>();
    private BluetoothGattServer server;
    private BluetoothGatt client;
    private BluetoothLeScanner scanner;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothGattCharacteristic pipe;
    private BluetoothDevice peer;
    private Wire.Invitation ticket;
    private Conversation chat;
    private final boolean host;
    private boolean closed,closing,writing,scanning,advertising,linked;
    private long started,deadline,writeSince;
    private int failCode;

    BleLink(Context context, Screen ui, boolean host, String language) {
        this.context=context.getApplicationContext();
        this.ui=ui;
        this.host=host;
        this.language=language;
        manager=context.getSystemService(BluetoothManager.class);
        adapter=manager==null?null:manager.getAdapter();
    }
    private static long now() { return SystemClock.elapsedRealtime(); }
    private void later(Runnable action) {
        main.post(()->{ if(!closed) safe(action); });
    }
    private void safe(Runnable action) {
        try { action.run(); }
        catch(SecurityException ex) { fail(Problem.PERMISSION,0); }
        catch(RuntimeException ex) { fail(Problem.GATT,0); }
    }
    private final Runnable tick=new Runnable() {
        public void run() {
            if(closed) return;
            if(closing && now()>=deadline) { fail(Problem.CANCELLED,0); return; }
            if(!linked && now()>=deadline) { fail(started==0?Problem.EXPIRED:Problem.TIMEOUT,failCode); return; }
            if(writing && now()-writeSince>6000) { fail(Problem.TIMEOUT,failCode); return; }
            if(chat!=null && chat.expired(now())) { fail(Problem.ACK,0); return; }
            safe(()->{if(!adapter.isEnabled()) fail(Problem.OFF,0);});
            if(!closed) main.postDelayed(this,400);
        }
    };

    void begin() {
        safe(()->{
            if(adapter==null){ fail(Problem.NO_BLE,0); return; }
            if(!adapter.isEnabled()){ fail(Problem.OFF,0); return; }
            deadline=now()+(host?12000:90000);
            main.postDelayed(tick,400);
            if(host) publish();
            else listen();
        });
    }
    private void publish() {
        ui.stage(Stage.START);
        advertiser=adapter.getBluetoothLeAdvertiser();
        if(advertiser==null){ fail(Problem.ADVERTISE,0); return; }
        ticket=Wire.Invitation.create();
        chat=new Conversation(ticket,true,language,this);
        server=manager.openGattServer(context,serverCb);
        if(server==null){fail(Problem.ADVERTISE,0);return;}
        BluetoothGattService svc=new BluetoothGattService(ticket.service,BluetoothGattService.SERVICE_TYPE_PRIMARY);
        pipe=new BluetoothGattCharacteristic(Wire.PIPE,
                BluetoothGattCharacteristic.PROPERTY_WRITE|BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_WRITE);
        pipe.addDescriptor(new BluetoothGattDescriptor(Wire.CCCD,
                BluetoothGattDescriptor.PERMISSION_READ|BluetoothGattDescriptor.PERMISSION_WRITE));
        svc.addCharacteristic(pipe);
        if(!server.addService(svc)) fail(Problem.ADVERTISE,0);
    }
    private void advertise() {
        AdvertiseSettings cfg=new AdvertiseSettings.Builder().setConnectable(true)
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build();
        AdvertiseData data=new AdvertiseData.Builder().setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false).addServiceUuid(new ParcelUuid(ticket.service)).build();
        advertising=true;
        advertiser.startAdvertising(cfg,data,advCb);
    }
    private final AdvertiseCallback advCb=new AdvertiseCallback(){
        public void onStartSuccess(AdvertiseSettings settings) {
            later(()->{ if(peer==null){deadline=now()+90000;ui.invite(ticket.encode());} });
        }
        public void onStartFailure(int error){ later(()->fail(Problem.ADVERTISE,error)); }
    };
    private void stopAdvertising() {
        if(advertising && advertiser!=null) advertiser.stopAdvertising(advCb);
        advertising=false;
    }
    private void listen() {
        scanner=adapter.getBluetoothLeScanner();
        if(scanner==null){ fail(Problem.SCAN,0); return; }
        ScanSettings settings=new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0).build();
        scanning=true;
        scanner.startScan(null,settings,scanCb);
    }
    private final ScanCallback scanCb=new ScanCallback() {
        public void onScanResult(int type, ScanResult result){ later(()->saw(result)); }
        public void onBatchScanResults(List<ScanResult> results){ later(()->{for(ScanResult r:results) saw(r);}); }
        public void onScanFailed(int code){ later(()->fail(Problem.SCAN,code)); }
    };
    private void saw(ScanResult r) {
        if(!scanning || client!=null || r.getScanRecord()==null || !r.isConnectable()) return;
        List<ParcelUuid> ids=r.getScanRecord().getServiceUuids();
        if(ids==null) return;
        for(ParcelUuid u:ids) {
            UUID id=u.getUuid();
            if(ticket!=null && id.equals(ticket.service)) { dial(r.getDevice()); return; }
            if(ticket==null && id.version()==4 && id.variant()==2) {
                if(nearby.size()>=64) nearby.remove(nearby.keySet().iterator().next());
                nearby.put(id,r);
            }
        }
    }
    void found(Wire.Invitation invite) {
        if(closed || host || ticket!=null) return;
        safe(()->{
            ticket=invite;
            chat=new Conversation(ticket,false,language,this);
            started=now(); deadline=started+15000;
            ui.stage(Stage.LOOK);
            ScanResult seen=nearby.get(ticket.service);
            nearby.clear();
            if(seen!=null && SystemClock.elapsedRealtimeNanos()-seen.getTimestampNanos()<8_000_000_000L)
                dial(seen.getDevice());
        });
    }
    private void stopScanning() {
        if(scanning && scanner!=null) scanner.stopScan(scanCb);
        scanning=false; nearby.clear();
    }
    private void dial(BluetoothDevice device) {
        stopScanning();
        ui.stage(Stage.CONNECT);
        peer=device;
        client=device.connectGatt(context,false,clientCb,BluetoothDevice.TRANSPORT_LE);
        if(client==null) fail(Problem.CONNECT,0);
    }

    private final BluetoothGattCallback clientCb=new BluetoothGattCallback() {
        public void onConnectionStateChange(BluetoothGatt g,int status,int state) {
            later(()->{
                if(g!=client) return;
                if(status!=BluetoothGatt.GATT_SUCCESS || state==BluetoothProfile.STATE_DISCONNECTED) {
                    fail(linked?Problem.LOST:Problem.CONNECT,status); return;
                }
                if(state==BluetoothProfile.STATE_CONNECTED) {
                    ui.stage(Stage.DISCOVER);
                    if(!g.discoverServices()) fail(Problem.GATT,0);
                }
            });
        }
        public void onServicesDiscovered(BluetoothGatt g,int status) {
            later(()->{
                if(g!=client) return;
                if(status!=BluetoothGatt.GATT_SUCCESS){fail(Problem.GATT,status);return;}
                BluetoothGattService svc=g.getService(ticket.service);
                if(svc==null){fail(Problem.GATT,-1);return;}
                pipe=svc.getCharacteristic(Wire.PIPE);
                if(pipe==null || !g.setCharacteristicNotification(pipe,true)){fail(Problem.GATT,-2);return;}
                BluetoothGattDescriptor d=pipe.getDescriptor(Wire.CCCD);
                if(d==null){fail(Problem.GATT,-3);return;}
                ui.stage(Stage.SUBSCRIBE);
                byte[] b=BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                boolean ok;
                if(Build.VERSION.SDK_INT>=33) ok=g.writeDescriptor(d,b)==BluetoothStatusCodes.SUCCESS;
                else ok=d.setValue(b) && g.writeDescriptor(d);
                if(!ok) fail(Problem.GATT,-4);
            });
        }
        public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status) {
            later(()->{
                if(g!=client || !Wire.CCCD.equals(d.getUuid()))return;
                if(status!=BluetoothGatt.GATT_SUCCESS){fail(Problem.GATT,status);return;}
                ui.stage(Stage.VERIFY);
                try { chat.start(); } catch(Exception ex){ fail(Problem.VERIFY,0); }
            });
        }
        public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status) {
            later(()->{if(g==client && Wire.PIPE.equals(c.getUuid())) sentPart(status);});
        }
        public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c) {
            if(Build.VERSION.SDK_INT<33 && c.getValue()!=null) changed(g,c,c.getValue().clone());
        }
        public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data) {
            changed(g,c,data.clone());
        }
        private void changed(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data) {
            later(()->{ if(g==client && Wire.PIPE.equals(c.getUuid())) accept(data); });
        }
    };

    private boolean ourDescriptor(BluetoothGattDescriptor d) {
        return d!=null && Wire.CCCD.equals(d.getUuid()) && d.getCharacteristic()!=null &&
                Wire.PIPE.equals(d.getCharacteristic().getUuid());
    }
    private final BluetoothGattServerCallback serverCb=new BluetoothGattServerCallback() {
        public void onServiceAdded(int status,BluetoothGattService svc) {
            later(()->{
                if(status!=BluetoothGatt.GATT_SUCCESS){fail(Problem.ADVERTISE,status);return;}
                if(ticket.service.equals(svc.getUuid())) advertise();
            });
        }
        public void onConnectionStateChange(BluetoothDevice device,int status,int state) {
            later(()->{if(device.equals(peer) && state==BluetoothProfile.STATE_DISCONNECTED) fail(Problem.LOST,status);});
        }
        public void onDescriptorReadRequest(BluetoothDevice device,int id,int offset,BluetoothGattDescriptor d) {
            later(()->{
                boolean ok=ourDescriptor(d) && offset==0;
                byte[] data=device.equals(peer)?BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE:
                        BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
                server.sendResponse(device,id,ok?BluetoothGatt.GATT_SUCCESS:BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,0,ok?data:null);
            });
        }
        public void onDescriptorWriteRequest(BluetoothDevice device,int id,BluetoothGattDescriptor d,boolean prepared,
                                             boolean respond,int offset,byte[] data) {
            later(()->{
                boolean subscribe=Arrays.equals(data,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                boolean unsubscribe=Arrays.equals(data,BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE);
                boolean ok=ourDescriptor(d) && offset==0 && !prepared && (peer==null || device.equals(peer))
                        && (subscribe || unsubscribe);
                if(respond) server.sendResponse(device,id,ok?BluetoothGatt.GATT_SUCCESS:BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,0,null);
                if(!ok) return;
                if(unsubscribe && device.equals(peer)) {fail(Problem.LOST,0);return;}
                if(subscribe && peer==null) {
                    peer=device; started=now(); deadline=started+15000;
                    stopAdvertising(); ui.stage(Stage.VERIFY);
                }
            });
        }
        public void onCharacteristicWriteRequest(BluetoothDevice device,int id,BluetoothGattCharacteristic c,boolean prepared,
                                                  boolean respond,int offset,byte[] data) {
            later(()->{
                boolean ok=device.equals(peer) && Wire.PIPE.equals(c.getUuid()) && offset==0 && !prepared
                        && data!=null && data.length>0 && data.length<=Wire.CHUNK;
                if(respond) server.sendResponse(device,id,ok?BluetoothGatt.GATT_SUCCESS:BluetoothGatt.GATT_WRITE_NOT_PERMITTED,0,null);
                if(ok) accept(data);
            });
        }
        public void onExecuteWrite(BluetoothDevice d,int id,boolean execute) {
            later(()->server.sendResponse(d,id,BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,0,null));
        }
        public void onNotificationSent(BluetoothDevice d,int status) {
            later(()->{ if(d.equals(peer)) sentPart(status); });
        }
    };

    private void accept(byte[] data) {
        try { chat.consume(data); }
        catch(Exception ex){ fail(Problem.VERIFY,0); }
    }
    @Override public void transmit(List<byte[]> parts) {
        if(closed) return;
        if(queue.size()+parts.size()>640){fail(Problem.GATT,-5);return;}
        queue.addAll(parts);
        pump();
    }
    private void sentPart(int status) {
        if(!writing) return;
        if(status!=BluetoothGatt.GATT_SUCCESS){fail(Problem.GATT,status);return;}
        writing=false;
        pump();
    }
    private void pump() {
        if(closed || writing) return;
        if(queue.isEmpty()) {
            if(closing) main.postDelayed(()->fail(Problem.CANCELLED,0),150);
            return;
        }
        byte[] b=queue.removeFirst();
        writing=true; writeSince=now();
        boolean ok;
        if(host) {
            if(Build.VERSION.SDK_INT>=33) ok=server.notifyCharacteristicChanged(peer,pipe,false,b)==BluetoothStatusCodes.SUCCESS;
            else ok=pipe.setValue(b) && server.notifyCharacteristicChanged(peer,pipe,false);
        } else {
            if(Build.VERSION.SDK_INT>=33) ok=client.writeCharacteristic(pipe,b,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
            else {
                pipe.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                ok=pipe.setValue(b) && client.writeCharacteristic(pipe);
            }
        }
        if(!ok) fail(Problem.GATT,-6);
    }
    @Override public boolean canSend(){return !closed && !closing && chat!=null && chat.canSend();}
    @Override public int post(String message) {
        if(!canSend()) return -1;
        try {int id=chat.sendText(message,now());return closed?-1:id;}
        catch(Exception ex){fail(Problem.GATT,0);return -1;}
    }
    @Override public void connected(String language){
        if(!closed){ linked=true; ui.ready(language,now()-started,host); }
    }
    @Override public Conversation.Node node(){return chat.node();}
    @Override public boolean prefersOpus(){return chat.prefersOpus();}
    @Override public boolean localOpus(){return chat.localOpus();}
    @Override public boolean legacy(){return chat.legacy();}
    @Override public boolean canUseOpus(String from,String to){return ui.canUseOpus(from,to);}
    @Override public void opusTranslated(int id,String value){if(!closed)ui.translation(id,value,true);}
    @Override public boolean hasBackup(){return chat.hasBackup();}
    @Override public boolean canTranslate(String source,String target){return ui.canTranslate(source,target);}
    @Override public void received(int id,String message){ if(!closed) ui.incoming(id,message); }
    @Override public void translated(int id,String value){if(!closed)ui.translation(id,value,false);}
    @Override public void backupRequested(int id){if(!closed)ui.backup(id);}
    @Override public boolean attach(int id,String value) {return attach(id,value,false);}
    @Override public boolean attach(int id,String value,boolean opus) {
        if(closed || closing || chat==null)return false;
        boolean saturated=queue.size()>480;
        try {return chat.attach(id,saturated?null:value,opus) && !closed && !saturated;}
        catch(Exception ex){fail(Problem.GATT,0);return false;}
    }
    @Override public boolean askBackup(int id) {
        if(closed || closing || chat==null)return false;
        try {return chat.askBackup(id) && !closed;}
        catch(Exception ex){fail(Problem.GATT,0);return false;}
    }
    @Override public void delivered(int id){ if(!closed) ui.receipt(id); }
    @Override public void remoteLeft(){ fail(Problem.LEFT,0); }
    @Override public void leave() {
        if(closed || closing) return;
        if(!linked){fail(Problem.CANCELLED,0);return;}
        closing=true;
        deadline=now()+1200;
        ui.stage(Stage.CLOSING);
        try { chat.leave(); } catch(Exception ex){fail(Problem.CANCELLED,0);}
    }
    private void fail(Problem problem,int status) {
        if(closed) return;
        close();
        ui.ended(closing?Problem.CANCELLED:problem,status);
    }
    private static void cleanup(Runnable r){ try{r.run();}catch(RuntimeException ignored){} }
    @Override public void close() {
        if(closed) return;
        closed=true;
        main.removeCallbacksAndMessages(null);
        cleanup(this::stopScanning);
        cleanup(this::stopAdvertising);
        if(client!=null){cleanup(client::disconnect);cleanup(client::close);}
        if(server!=null) {
            if(peer!=null) cleanup(()->server.cancelConnection(peer));
            cleanup(server::clearServices);
            cleanup(server::close);
        }
        if(chat!=null) chat.close();
        queue.clear();
        nearby.clear();
        peer=null; server=null; client=null; pipe=null;
    }
}
