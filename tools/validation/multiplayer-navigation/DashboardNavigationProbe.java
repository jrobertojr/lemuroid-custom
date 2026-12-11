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
                DatagramPacket p=new DatagramPacket(buf,buf.length);server.receive(p);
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
                    if(id==7)chats.incrementAndGet();
                }
            }catch(SocketTimeoutException ignored){}catch(Exception e){if(!stop)android.util.Log.e("NavigationProbe","Local mock error",e);}
        },"navigation-local-server");worker.setDaemon(true);worker.start();return worker;
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();Thread worker=null;
        try {
            unit=Class.forName("kotlin.Unit").getField("INSTANCE").get(null);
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
            Class<?> targetClass=Class.forName("com.swordfish.lemuroid.app.shared.hub.PreGameChatTarget");
            Object target=Arrays.stream(targetClass.getConstructors()).filter(c->c.getParameterCount()==4).findFirst().get().newInstance("127.0.0.1",server.getLocalPort(),"SIMULACAO LOCAL",null);
            Object back=fn("kotlin.jvm.functions.Function0",()->{backs.incrementAndGet();return unit;});
            Class<?> f2=Class.forName("kotlin.jvm.functions.Function2");
            Method render=Arrays.stream(Class.forName("com.swordfish.lemuroid.app.shared.hub.MultiplayerChatScreenKt").getMethods()).filter(m->m.getName().equals("MultiplayerChatScreen")).findFirst().get();
            Object content=java.lang.reflect.Proxy.newProxyInstance(f2.getClassLoader(),new Class<?>[]{f2},(p,m,a)->{
                if(m.getName().equals("invoke")){try{render.invoke(null,target,"Teste local",theme,visuals,true,back,null,a[0],0,0);return unit;}catch(InvocationTargetException e){throw e.getCause();}}
                if(m.getName().equals("hashCode"))return System.identityHashCode(p);if(m.getName().equals("equals"))return p==a[0];return "Local chat composition";
            });
            runOnMainSync(()->{try{
                int id=getTargetContext().getResources().getIdentifier("tv_themed_compose","id",getTargetContext().getPackageName());View compose=activity.findViewById(id);composeHost=compose;compose.setVisibility(View.VISIBLE);compose.setFocusableInTouchMode(true);compose.requestFocus();
                int nav=getTargetContext().getResources().getIdentifier("nav_host_fragment","id",getTargetContext().getPackageName());View nativeNav=activity.findViewById(nav);if(nativeNav!=null)nativeNav.setVisibility(View.GONE);
                compose.getClass().getMethod("setContent",f2).invoke(compose,content);
            }catch(Exception e){throw new RuntimeException(e);}});
            await("Olá pessoal!",false);key(KeyEvent.KEYCODE_DPAD_UP);
            await("Olá pessoal!",true);await("Mensagem local 170",false);
            check(true,"Production chat renders and focuses the first quick phrase");
            key(KeyEvent.KEYCODE_DPAD_DOWN);await("Bora jogar?",true);check(true,"D-pad moves to next phrase without sending");
            key(KeyEvent.KEYCODE_DPAD_LEFT);await("HISTÓRICO",true);float historyBefore=historyPosition();
            key(KeyEvent.KEYCODE_DPAD_UP);key(KeyEvent.KEYCODE_DPAD_UP);key(KeyEvent.KEYCODE_DPAD_UP);
            float historyAfter=historyPosition();
            check(historyAfter<historyBefore,"Focused history scrolls to older messages ("+historyBefore+" -> "+historyAfter+")");
            File image=new File(getTargetContext().getFilesDir(),"multiplayer-navigation-probe.png");Bitmap shot=getUiAutomation().takeScreenshot();if(shot!=null){try(FileOutputStream stream=new FileOutputStream(image)){shot.compress(Bitmap.CompressFormat.PNG,100,stream);}shot.recycle();}
            key(KeyEvent.KEYCODE_DPAD_RIGHT);await("Bora jogar?",true);check(true,"Right returns from history to the selected phrase");
            key(KeyEvent.KEYCODE_BUTTON_X);await("ENVIAR MENSAGEM NO CHAT",false);
            key(KeyEvent.KEYCODE_BUTTON_B);await("Bora jogar?",true);check(backs.get()==0,"B dismisses compose dialog without leaving chat");
            for(int i=0;i<14&&!ui(true).contains("Digitar");i++)key(KeyEvent.KEYCODE_DPAD_DOWN);
            for(int i=0;i<5&&!ui(true).contains("Digitar");i++)key(KeyEvent.KEYCODE_DPAD_RIGHT);
            await("Digitar",true);key(KeyEvent.KEYCODE_BUTTON_A);await("ENVIAR MENSAGEM NO CHAT",false);
            key(KeyEvent.KEYCODE_BUTTON_B);check(backs.get()==0,"A on focused Digitar opens compose instead of sending a phrase");
            long t=SystemClock.uptimeMillis();sendKeySync(new KeyEvent(t,t,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_B,0,0,-1,0,0,InputDevice.SOURCE_GAMEPAD));waitForIdleSync();SystemClock.sleep(150);
            check(backs.get()==0,"Orphan B release is ignored");
            key(KeyEvent.KEYCODE_BUTTON_B);check(backs.get()==1,"Paired B invokes Back; TV displays a hint instead of a close button");
            check(chats.get()==0,"Navigation sent zero chat messages to the local server");
            check(theme.equals(manager.getMethod("getActiveTheme",Context.class).invoke(config,getTargetContext())),"Theme preference is preserved");
            result.putString("result","PASS "+checks.size()+" checks; localUDP only; zero chat sends; screenshot="+image.getName());result.putString("checks",checks.toString());finish(0,result);
        }catch(Throwable e){
            try { Bitmap failure=getUiAutomation().takeScreenshot();if(failure!=null){try(FileOutputStream f=new FileOutputStream(new File(getTargetContext().getFilesDir(),"multiplayer-navigation-failure.png"))){failure.compress(Bitmap.CompressFormat.PNG,100,f);}failure.recycle();}}catch(Exception ignored){}
            result.putString("focus",ui(true));result.putString("error",android.util.Log.getStackTraceString(e));result.putString("checks",checks.toString());finish(1,result);}
        finally{if(activity!=null)runOnMainSync(()->activity.finish());stop=true;if(server!=null)server.close();if(worker!=null)try{worker.join(1000);}catch(InterruptedException ignored){}}
    }
}
