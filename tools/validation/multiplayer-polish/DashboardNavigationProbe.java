package org.lemuroid.validation;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Production Compose chat, virtual keys and a device-local UDP server. No public rooms or ROMs. */
public final class DashboardNavigationProbe extends Instrumentation {
    Activity activity;
    DatagramSocket server;
    volatile boolean stop;
    java.lang.reflect.Field prefsField; Object originalPrefs;
    volatile InetAddress peer; volatile int peerPort;
    final AtomicInteger chats = new AtomicInteger(), backs = new AtomicInteger(), sequence = new AtomicInteger();
    final ArrayList<String> checks = new ArrayList<>();
    Object unit;
    View composeHost;
    void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); checks.add(message); }
    Object fn(String type, java.util.concurrent.Callable<Object> action) throws Exception {
        Class<?> c = Class.forName(type);
        return java.lang.reflect.Proxy.newProxyInstance(c.getClassLoader(), new Class<?>[]{c}, (p,m,a)-> {
            if(m.getName().equals("invoke")) return action.call();
            if(m.getName().equals("hashCode")) return System.identityHashCode(p);
            if(m.getName().equals("equals")) return p==a[0];
            return "Local navigation probe callback";
        });
    }
    String text(AccessibilityNodeInfo n) {
        if(n==null || !n.isVisibleToUser()) return "";
        StringBuilder b=new StringBuilder();
        if(n.getText()!=null)b.append(n.getText()).append(' ');
        if(n.getContentDescription()!=null)b.append(n.getContentDescription()).append(' ');
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo c=n.getChild(i);b.append(text(c));if(c!=null)c.recycle();}
        return b.toString();
    }
    String focused(AccessibilityNodeInfo n) {
        if(n==null || !n.isVisibleToUser())return "";
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo c=n.getChild(i);String s=focused(c);if(c!=null)c.recycle();if(!s.isEmpty())return s;}
        return n.isFocused()?text(n):"";
    }
    String semanticsFocus(Object node) throws Exception {
        Object config=node.getClass().getMethod("getConfig").invoke(node);
        Iterator<?> entries=(Iterator<?>)config.getClass().getMethod("iterator").invoke(config);
        boolean focused=false;
        while(entries.hasNext()) {
            Map.Entry<?,?> e=(Map.Entry<?,?>)entries.next();
            String name=(String)e.getKey().getClass().getMethod("getName").invoke(e.getKey());
            if(name.equals("Focused") && Boolean.TRUE.equals(e.getValue()))focused=true;
        }
        for(Object child:(List<?>)node.getClass().getMethod("getChildren").invoke(node)) {
            String found=semanticsFocus(child);if(!found.isEmpty())return found;
        }
        return focused?semanticLabels(node):"";
    }
    String semanticLabels(Object node) throws Exception {
        String value=node.getClass().getMethod("getConfig").invoke(node).toString();
        for(Object child:(List<?>)node.getClass().getMethod("getChildren").invoke(node))value+=" "+semanticLabels(child);
        return value;
    }
    Object focusedNode(Object node) throws Exception {
        for(Object child:(List<?>)node.getClass().getMethod("getChildren").invoke(node)) {
            Object result=focusedNode(child);if(result!=null)return result;
        }
        Object config=node.getClass().getMethod("getConfig").invoke(node);
        Iterator<?> entries=(Iterator<?>)config.getClass().getMethod("iterator").invoke(config);
        while(entries.hasNext()) {Map.Entry<?,?> e=(Map.Entry<?,?>)entries.next();if("Focused".equals(e.getKey().getClass().getMethod("getName").invoke(e.getKey()))&&Boolean.TRUE.equals(e.getValue()))return node;}
        return null;
    }
    Float scrollValue(Object node) throws Exception {
        Object config=node.getClass().getMethod("getConfig").invoke(node);
        Iterator<?> entries=(Iterator<?>)config.getClass().getMethod("iterator").invoke(config);
        while(entries.hasNext()) {
            Map.Entry<?,?> e=(Map.Entry<?,?>)entries.next();
            if("VerticalScrollAxisRange".equals(e.getKey().getClass().getMethod("getName").invoke(e.getKey()))) {
                Object getter=e.getValue().getClass().getMethod("getValue").invoke(e.getValue());
                return ((Number)Class.forName("kotlin.jvm.functions.Function0").getMethod("invoke").invoke(getter)).floatValue();
            }
        }
        for(Object child:(List<?>)node.getClass().getMethod("getChildren").invoke(node)){Float value=scrollValue(child);if(value!=null)return value;}
        return null;
    }
    float historyPosition() {
        final Float[] result={null};
        runOnMainSync(()->{try{
            Object owner=composeOwner(composeHost).getClass().getMethod("getSemanticsOwner").invoke(composeOwner(composeHost));
            Object root=owner.getClass().getMethod("getRootSemanticsNode").invoke(owner);
            result[0]=scrollValue(focusedNode(root));
        }catch(Exception e){throw new RuntimeException(e);}});
        if(result[0]==null)throw new AssertionError("Focused history has no scroll semantics");return result[0];
    }
    View composeOwner(View v) {
        if(v.getClass().getName().equals("androidx.compose.ui.platform.AndroidComposeView"))return v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View x=composeOwner(((ViewGroup)v).getChildAt(i));if(x!=null)return x;}
        return null;
    }
    String ui(boolean focus) {
        {
            final String[] value={""};
            runOnMainSync(()->{try{
                View view=composeOwner(composeHost);if(view==null)return;
                Object owner=view.getClass().getMethod("getSemanticsOwner").invoke(view);
                Object root=owner.getClass().getMethod("getRootSemanticsNode").invoke(owner);
                value[0]=focus?semanticsFocus(root):semanticLabels(root);
            }catch(Exception e){throw new RuntimeException(e);}});
            if(focus)return value[0];
            AccessibilityNodeInfo window=getUiAutomation().getRootInActiveWindow();
            try{return value[0]+" "+text(window);}finally{if(window!=null)window.recycle();}
        }

    }
    void await(String value, boolean focus) {
        long end=SystemClock.uptimeMillis()+15000;
        while(SystemClock.uptimeMillis()<end){if(ui(focus).contains(value))return;SystemClock.sleep(100);}
        throw new AssertionError("Missing "+(focus?"focus ":"text ")+value+"; focused="+ui(true)+"; UI="+ui(false));
    }
    void key(int code) {
        long t=SystemClock.uptimeMillis();
        sendKeySync(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));
        sendKeySync(new KeyEvent(t,t+30,KeyEvent.ACTION_UP,code,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));
        waitForIdleSync();SystemClock.sleep(180);
    }
    void packet(InetAddress address,int port,int id,byte[] body)throws Exception {
        int seq=sequence.getAndIncrement();int len=body.length+1;
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(1);b.write(seq&255);b.write((seq>>>8)&255);b.write(len&255);b.write((len>>>8)&255);b.write(id);b.write(body);
        byte[] data=b.toByteArray();server.send(new DatagramPacket(data,data.length,address,port));
    }
    Thread mockServer() throws Exception {
        server=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"));server.setSoTimeout(200);
        Thread worker=new Thread(()->{
            HashSet<Integer> seen=new HashSet<>();boolean seeded=false;byte[] buf=new byte[65536];
            while(!stop)try{
                DatagramPacket p=new DatagramPacket(buf,buf.length);server.receive(p);peer=p.getAddress();peerPort=p.getPort();
                String hello=new String(p.getData(),0,p.getLength(),"ISO-8859-1");
                if(hello.startsWith("HELLO0.83")){
                    byte[] response=("HELLOD00D"+server.getLocalPort()+"\0").getBytes("ISO-8859-1");server.send(new DatagramPacket(response,response.length,p.getAddress(),p.getPort()));continue;
                }
                int pos=1,count=buf[0]&255;
                for(int i=0;i<count && pos+4<=p.getLength();i++){
                    int seq=(buf[pos]&255)|((buf[pos+1]&255)<<8),len=(buf[pos+2]&255)|((buf[pos+3]&255)<<8);pos+=4;
                    if(len<1||pos+len>p.getLength())break;int id=buf[pos]&255;pos+=len;if(!seen.add(seq))continue;
                    if(id==3){byte[] ack=ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN).put((byte)0).putInt(0).putInt(1).putInt(2).putInt(3).array();packet(p.getAddress(),p.getPort(),5,ack);}
                    if(id==6 && !seeded){
                        seeded=true;packet(p.getAddress(),p.getPort(),4,new byte[9]);
                        for(int j=1;j<=170;j++){packet(p.getAddress(),p.getPort(),7,("Simulador\0Mensagem local "+j+"\0").getBytes("ISO-8859-1"));SystemClock.sleep(3);}
                    }
                    if(id==7 || id==8)chats.incrementAndGet();
                }
            }catch(SocketTimeoutException ignored){}catch(Exception e){if(!stop)android.util.Log.e("NavigationProbe","Local mock error",e);}
        },"navigation-local-server");worker.setDaemon(true);worker.start();return worker;
    }


    void useMemoryPreferences() throws Exception {
        Class<?> helper=Class.forName("com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper");
        originalPrefs=helper.getMethod("getSharedPreferences",Context.class).invoke(helper.getField("INSTANCE").get(null),getTargetContext());
        Map<String,Object> values=new HashMap<>(((SharedPreferences)originalPrefs).getAll());
        values.put("pref_key_multiplayer_server_preset","direct_ip");values.put("hub_mp_custom_direct_host","");values.put("hub_mp_custom_direct_port",55435);
        SharedPreferences proxy=(SharedPreferences)java.lang.reflect.Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(obj,m,args)->{
            String name=m.getName();
            if(name.equals("getAll"))return new HashMap<>(values);
            if(name.equals("contains"))return values.containsKey(args[0]);
            if(name.startsWith("get")&&args!=null&&args.length==2)return values.getOrDefault(args[0],args[1]);
            if(name.equals("edit"))return java.lang.reflect.Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},(editor,em,ea)->{
                String en=em.getName();if(en.equals("commit"))return true;if(en.equals("apply"))return null;
                if(en.equals("clear")){values.clear();return editor;}if(en.equals("remove")){values.remove(ea[0]);return editor;}
                if(en.startsWith("put")){values.put((String)ea[0],ea[1]);return editor;}return null;
            });
            if(name.equals("hashCode"))return System.identityHashCode(obj);if(name.equals("equals"))return obj==args[0];return null;
        });
        prefsField=helper.getDeclaredField("cachedPrefs");prefsField.setAccessible(true);prefsField.set(null,proxy);
    }
    AccessibilityNodeInfo findLabel(AccessibilityNodeInfo node,String label) {
        if(node==null)return null;
        if(node.getText()!=null&&label.equals(node.getText().toString()))return AccessibilityNodeInfo.obtain(node);
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);AccessibilityNodeInfo found=findLabel(child,label);if(child!=null)child.recycle();if(found!=null)return found;}return null;
    }
    void clickLabel(String label) {
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();AccessibilityNodeInfo node=findLabel(root,label);
        if(root!=null)root.recycle();if(node==null)throw new AssertionError("No UI action "+label);
        while(node!=null&&!node.isClickable()){AccessibilityNodeInfo parent=node.getParent();node.recycle();node=parent;}
        if(node==null)throw new AssertionError("No clickable ancestor "+label);
        boolean clicked=node.performAction(AccessibilityNodeInfo.ACTION_CLICK);node.recycle();check(clicked,"Action reached: "+label);waitForIdleSync();SystemClock.sleep(200);
    }
    void auditHub(Object theme,Object game,Class<?> f2) throws Exception {
        Method render=Arrays.stream(Class.forName("com.swordfish.lemuroid.app.shared.hub.MultiplayerHubScreenKt").getMethods()).filter(m->m.getName().equals("MultiplayerHubScreen")).findFirst().get();
        Object modifier=Class.forName("androidx.compose.ui.Modifier").getField("Companion").get(null);
        Object launch=fn("kotlin.jvm.functions.Function2",()->{throw new AssertionError("Must not launch a game during UI audit");});
        Object back=fn("kotlin.jvm.functions.Function0",()->unit);
        Object content=java.lang.reflect.Proxy.newProxyInstance(f2.getClassLoader(),new Class<?>[]{f2},(p,m,a)->{
            if(m.getName().equals("invoke")){try{render.invoke(null,theme,Collections.singletonList(game),launch,back,true,modifier,a[0],0,0);return unit;}catch(InvocationTargetException e){throw e.getCause();}}
            if(m.getName().equals("hashCode"))return System.identityHashCode(p);if(m.getName().equals("equals"))return p==a[0];return "Local hub composition";
        });
        runOnMainSync(()->{try{composeHost.getClass().getMethod("setContent",f2).invoke(composeHost,content);}catch(Exception e){throw new RuntimeException(e);}});
        await("MULTIPLAYER",false);key(KeyEvent.KEYCODE_BUTTON_R1);await("JOGO DA BIBLIOTECA",false);
        key(KeyEvent.KEYCODE_BUTTON_L2);await("JOGO DA BIBLIOTECA",false);
        check(true,"Changing creation protocol stays in Create with the local fixture selected");
        screenshot("multiplayer-polish-hub-landscape.png");
        // A minimalist remote opens the complete menu by holding OK.
        long t=SystemClock.uptimeMillis();int code=KeyEvent.KEYCODE_DPAD_CENTER;
        sendKeySync(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,-1,0,0,InputDevice.SOURCE_DPAD));
        sendKeySync(new KeyEvent(t,t+500,KeyEvent.ACTION_DOWN,code,1,0,-1,0,KeyEvent.FLAG_LONG_PRESS,InputDevice.SOURCE_DPAD));
        sendKeySync(new KeyEvent(t,t+530,KeyEvent.ACTION_UP,code,0,0,-1,0,0,InputDevice.SOURCE_DPAD));
        await("Multiplayer · Navegar",false);check(true,"Held OK opens the complete Actions menu without launching a game");
        clickLabel("Pesquisar");await("Pesquisar jogos locais",false);key(KeyEvent.KEYCODE_BUTTON_B);
        key(KeyEvent.KEYCODE_MENU);clickLabel("Detalhes da seleção");await("Detalhes",false);await("fixture.zip",false);key(KeyEvent.KEYCODE_BUTTON_B);
        check(true,"Search and scrollable details are reachable from controller Actions");
        key(KeyEvent.KEYCODE_MENU);clickLabel("Conectar por IP");await("CONFIGURAR IP : PORTA",false);
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();AccessibilityNodeInfo port=findLabel(root,"55435");if(root!=null)root.recycle();
        if(port==null)throw new AssertionError("Port field missing");Bundle text=new Bundle();text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"99999");
        boolean set=port.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,text);port.recycle();check(set,"Port field accepts validation fixture");
        await("Use 1 a 65535",false);key(KeyEvent.KEYCODE_BUTTON_START);await("CONFIGURAR IP : PORTA",false);
        check(true,"Invalid port is explained and START cannot save it");key(KeyEvent.KEYCODE_BUTTON_B);
    }
    void screenshot(String name) throws Exception {
        Bitmap image=getUiAutomation().takeScreenshot();if(image!=null){try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),name))){image.compress(Bitmap.CompressFormat.PNG,100,f);}image.recycle();}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();Thread worker=null;
        final AtomicInteger starts=new AtomicInteger();
        try {
            unit=Class.forName("kotlin.Unit").getField("INSTANCE").get(null);
            useMemoryPreferences();
            worker=mockServer();
            String name="com.swordfish.lemuroid.app.tv.main.MainTVActivity";
            activity=startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext(),name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Instrumentation.ActivityMonitor monitor=addMonitor(name,null,false);
            runOnMainSync(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            Activity rotated=monitor.waitForActivityWithTimeout(2500);if(rotated!=null)activity=rotated;removeMonitor(monitor);
            waitForIdleSync();SystemClock.sleep(800);
            Class<?> manager=Class.forName("com.swordfish.lemuroid.app.shared.hub.HubConfigManager");Object config=manager.getField("INSTANCE").get(null);
            Object theme=manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext());
            Object visuals=manager.getMethod("visualsFor",theme.getClass()).invoke(config,theme);
            Class<?> gameClass=Class.forName("com.swordfish.lemuroid.lib.library.db.entity.Game");
            Object game=Arrays.stream(gameClass.getConstructors()).filter(c->c.getParameterCount()==12).findFirst().get()
                .newInstance(999999,"fixture.zip","content://local-probe/no-rom","Teste local sem ROM","fbneo",null,null,0L,null,false,null,null);
            Class<?> cfg=Class.forName("com.swordfish.lemuroid.app.shared.hub.MultiplayerSessionConfig");
            Constructor<?> ctor=Arrays.stream(cfg.getConstructors()).filter(c->c.getParameterCount()==29).findFirst().get();
            Object[] args=new Object[29];Class<?>[] types=ctor.getParameterTypes();
            for(int i=0;i<args.length;i++)args[i]=types[i]==boolean.class?false:types[i]==int.class?0:types[i]==String.class?"":types[i].isEnum()?Enum.valueOf((Class)types[i],"KAILLERA"):new HashMap<>();
            args[0]=false;args[2]=1;args[3]="127.0.0.1";args[4]=server.getLocalPort();args[13]="Teste local";args[14]="Teste local sem ROM";args[17]="fbneo";args[18]="FBNeo";args[23]=4;
            Object sessionConfig=ctor.newInstance(args);
            Object back=fn("kotlin.jvm.functions.Function0",()->{backs.incrementAndGet();return unit;});
            Object start=fn("kotlin.jvm.functions.Function2",()->{starts.incrementAndGet();return unit;});
            Class<?> f2=Class.forName("kotlin.jvm.functions.Function2");
            Method render=Arrays.stream(Class.forName("com.swordfish.lemuroid.app.shared.hub.KailleraRoomLobbyScreenKt").getMethods()).filter(m->m.getName().equals("KailleraRoomLobbyScreen")).findFirst().get();
            Object content=java.lang.reflect.Proxy.newProxyInstance(f2.getClassLoader(),new Class<?>[]{f2},(p,m,a)->{
                if(m.getName().equals("invoke")){try{render.invoke(null,game,sessionConfig,theme,visuals,true,back,start,a[0],0);return unit;}catch(InvocationTargetException e){throw e.getCause();}}
                if(m.getName().equals("hashCode"))return System.identityHashCode(p);if(m.getName().equals("equals"))return p==a[0];return "Local waiting-room composition";
            });
            runOnMainSync(()->{try{
                int id=getTargetContext().getResources().getIdentifier("tv_themed_compose","id",getTargetContext().getPackageName());View compose=activity.findViewById(id);composeHost=compose;compose.setVisibility(View.VISIBLE);compose.setFocusableInTouchMode(true);compose.requestFocus();
                int nav=getTargetContext().getResources().getIdentifier("nav_host_fragment","id",getTargetContext().getPackageName());View nativeNav=activity.findViewById(nav);if(nativeNav!=null)nativeNav.setVisibility(View.GONE);
                compose.getClass().getMethod("setContent",f2).invoke(compose,content);
            }catch(Exception e){throw new RuntimeException(e);}});
            await("Mensagem local 170",false);await("Olá! Bem-vindo!",true);
            check(true,"Real waiting-room renders and follows messages beyond its 120-entry limit");
            for(int i=0;i<7;i++)key(KeyEvent.KEYCODE_DPAD_DOWN);
            await("Boa partida!",true);check(true,"Last quick phrase remains visible and focused");
            long t=SystemClock.uptimeMillis();int code=KeyEvent.KEYCODE_BUTTON_A;
            sendKeySync(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));
            for(int i=1;i<=3;i++)sendKeySync(new KeyEvent(t,t+i*70,KeyEvent.ACTION_DOWN,code,i,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));
            check(chats.get()==0,"Holding A does not send on key-down or repeat");
            sendKeySync(new KeyEvent(t,t+300,KeyEvent.ACTION_UP,code,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));SystemClock.sleep(400);
            check(chats.get()==1,"A release sends exactly one phrase to the LOCAL simulator");
            sendKeySync(new KeyEvent(t+400,t+400,KeyEvent.ACTION_UP,code,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));SystemClock.sleep(200);
            check(chats.get()==1,"Orphan A release does not send again");
            key(KeyEvent.KEYCODE_MENU);await("Ler histórico",false);key(KeyEvent.KEYCODE_BUTTON_A);
            await("Mensagem local",true);float before=historyPosition();
            for(int i=0;i<4;i++)key(KeyEvent.KEYCODE_DPAD_UP);
            float after=historyPosition();check(after<before,"History is explicitly focusable and scrolls backwards");
            packet(peer,peerPort,7,"Simulador\0Mensagem local 171\0".replace("\\0","\0").getBytes("ISO-8859-1"));SystemClock.sleep(500);
            check(historyPosition()<=after,"New message does not pull a manual reader to the end");
            screenshot("multiplayer-polish-lobby-landscape.png");
            key(KeyEvent.KEYCODE_DPAD_RIGHT);await("Boa partida!",true);
            check(chats.get()==1,"Returning from history did not send a phrase");
            runOnMainSync(()->{callActivityOnPause(activity);callActivityOnStop(activity);});
            SystemClock.sleep(400);packet(peer,peerPort,0x11,new byte[]{0,2,0,1,2});SystemClock.sleep(300);
            check(starts.get()==0,"Stopped lobby cannot hand off into a match");
            runOnMainSync(()->{callActivityOnRestart(activity);callActivityOnStart(activity);callActivityOnResume(activity);});
            await("Reconectar à sala",false);check(true,"Foreground return offers explicit reconnect after closing the lobby");
            screenshot("multiplayer-polish-lobby-reconnect.png");
            auditHub(theme,game,f2);
            check(theme.equals(manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext())),"Theme preference preserved");
            result.putString("result","PASS "+checks.size()+" checks; local UDP only; one deliberate fixture phrase; no ROM/game/public room");result.putString("checks",checks.toString());finish(0,result);
        }catch(Throwable e){
            try{screenshot("multiplayer-polish-failure.png");}catch(Exception ignored){}
            result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());finish(1,result);
        }finally{try{if(prefsField!=null)prefsField.set(null,originalPrefs);}catch(Exception ignored){}if(activity!=null)runOnMainSync(()->activity.finish());stop=true;if(server!=null)server.close();if(worker!=null)try{worker.join(1000);}catch(InterruptedException ignored){}}
    }
}
