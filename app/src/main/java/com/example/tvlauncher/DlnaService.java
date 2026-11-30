package com.example.tvlauncher;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.UUID;

public class DlnaService extends Service {

    private static final String TAG = "DlnaService";
    private static final int PORT = 8088;
    private static final String MCAST_ADDR = "239.255.255.250";
    private static final String DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1";
    private static final String AVTRANSPORT_TYPE = "urn:schemas-upnp-org:service:AVTransport:1";
    private static final String RENDERING_TYPE = "urn:schemas-upnp-org:service:RenderingControl:1";

    private volatile boolean running = false;
    private String localIp = "127.0.0.1";
    private String udn;
    private volatile String currentUrl = "";
    private volatile String transportState = "STOPPED";
    private volatile int volume = 60;

    private WifiManager.MulticastLock multicastLock;
    private Thread ssdpThread;
    private Thread httpThread;

    @Override
    public void onCreate() {
        super.onCreate();
        localIp = resolveLocalIp();
        udn = "uuid:" + UUID.randomUUID().toString();

        WifiManager wm = (WifiManager) getSystemService(Context.WIFI_SERVICE);
        if (wm != null) {
            multicastLock = wm.createMulticastLock("tvlauncher_dlna");
            multicastLock.acquire();
        }

        startForeground(1, buildNotification());

        running = true;
        ssdpThread = new Thread(new SsdpRunnable(), "dlna-ssdp");
        httpThread = new Thread(new HttpRunnable(), "dlna-http");
        ssdpThread.start();
        httpThread.start();
        Log.i(TAG, "DLNA started at http://" + localIp + ":" + PORT + "/description.xml");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (multicastLock != null) {
            try { multicastLock.release(); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    private Notification buildNotification() {
        Intent ni = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, ni, 0);
        return new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentTitle("悦盒桌面")
                .setContentText("DLNA 投屏接收端运行中")
                .setContentIntent(pi)
                .setOngoing(true)
                .getNotification();
    }

    private String resolveLocalIp() {
        WifiManager wm = (WifiManager) getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return "127.0.0.1";
        int ip = wm.getConnectionInfo().getIpAddress();
        if (ip == 0) return "127.0.0.1";
        return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
    }

    private class SsdpRunnable implements Runnable {
        @Override
        public void run() {
            MulticastSocket socket = null;
            try {
                socket = new MulticastSocket(1900);
                socket.setReuseAddress(true);
                socket.joinGroup(InetAddress.getByName(MCAST_ADDR));
                byte[] buf = new byte[8192];
                while (running) {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    socket.receive(packet);
                    String msg = new String(packet.getData(), packet.getOffset(), packet.getLength(), "UTF-8");
                    if (!msg.toUpperCase().startsWith("M-SEARCH")) continue;
                    String st = headerValue(msg, "ST");
                    if (st == null || st.equals("ssdp:all") || st.equals("upnp:rootdevice")
                            || st.equals(DEVICE_TYPE) || st.contains("MediaRenderer")) {
                        sendResponse(socket, packet.getAddress(), packet.getPort());
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "SSDP error", e);
            } finally {
                if (socket != null) {
                    try { socket.leaveGroup(InetAddress.getByName(MCAST_ADDR)); } catch (Exception ignored) {}
                    socket.close();
                }
            }
        }
    }

    private void sendResponse(MulticastSocket socket, InetAddress addr, int port) {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 200 OK\r\n");
        sb.append("CACHE-CONTROL: max-age=1800\r\n");
        sb.append("EXT:\r\n");
        sb.append("LOCATION: http://").append(localIp).append(':').append(PORT).append("/description.xml\r\n");
        sb.append("SERVER: Android/4.4 UPnP/1.0 DLNADOC/1.50\r\n");
        sb.append("ST: ").append(DEVICE_TYPE).append("\r\n");
        sb.append("USN: ").append(udn).append("::").append(DEVICE_TYPE).append("\r\n");
        sb.append("\r\n");
        try {
            byte[] data = sb.toString().getBytes("UTF-8");
            socket.send(new DatagramPacket(data, data.length, addr, port));
        } catch (Exception ignored) {
        }
    }

    private class HttpRunnable implements Runnable {
        @Override
        public void run() {
            ServerSocket server = null;
            try {
                server = new ServerSocket(PORT);
                while (running) {
                    final Socket client = server.accept();
                    new Thread(new Runnable() {
                        @Override public void run() { handleClient(client); }
                    }, "dlna-http-client").start();
                }
            } catch (Exception e) {
                Log.e(TAG, "HTTP server error", e);
            } finally {
                if (server != null) {
                    try { server.close(); } catch (Exception ignored) {}
                }
            }
        }
    }

    private void handleClient(Socket client) {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), "UTF-8"));
            String line = br.readLine();
            if (line == null) return;
            String[] parts = line.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "/";

            StringBuilder headers = new StringBuilder();
            int contentLength = 0;
            String soapAction = "";
            while ((line = br.readLine()) != null && line.length() > 0) {
                headers.append(line).append("\r\n");
                String lower = line.toLowerCase();
                if (lower.startsWith("content-length:")) {
                    try { contentLength = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim()); } catch (Exception ignored) {}
                } else if (lower.startsWith("soapaction:")) {
                    soapAction = line.substring(line.indexOf(':') + 1).trim().replace("\"", "");
                }
            }
            String body = "";
            if (contentLength > 0) {
                char[] buf = new char[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int n = br.read(buf, read, contentLength - read);
                    if (n < 0) break;
                    read += n;
                }
                body = new String(buf, 0, read);
            }

            String response;
            if (method.equals("GET") && path.startsWith("/description.xml")) {
                response = describeXml();
            } else if (method.equals("GET") && path.contains("scpd.xml")) {
                response = scpdXml(path.contains("RenderingControl"));
            } else if (method.equals("POST") && path.contains("AVTransport")) {
                response = handleAvTransport(soapAction, body);
            } else if (method.equals("POST") && path.contains("RenderingControl")) {
                response = handleRendering(soapAction, body);
            } else if (method.equals("POST") && path.contains("event")) {
                response = "";
            } else {
                response = "";
            }

            OutputStream os = client.getOutputStream();
            if (response.length() == 0) {
                os.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes("UTF-8"));
            } else {
                byte[] data = response.getBytes("UTF-8");
                os.write(("HTTP/1.1 200 OK\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: "
                        + data.length + "\r\n\r\n").getBytes("UTF-8"));
                os.write(data);
            }
            os.flush();
        } catch (Exception e) {
            Log.e(TAG, "handleClient error", e);
        } finally {
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private String handleAvTransport(String action, String body) {
        if (action.contains("SetAVTransportURI")) {
            currentUrl = tagValue(body, "CurrentTrackURI");
            transportState = "STOPPED";
            Log.i(TAG, "SetAVTransportURI: " + currentUrl);
        } else if (action.contains("Play")) {
            if (currentUrl.length() > 0) {
                transportState = "PLAYING";
                Intent i = new Intent(this, PlayerActivity.class);
                i.putExtra("url", currentUrl);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        } else if (action.contains("Stop")) {
            transportState = "STOPPED";
            sendBroadcast(new Intent("com.example.tvlauncher.STOP"));
        } else if (action.contains("Pause")) {
            transportState = "PAUSED";
            sendBroadcast(new Intent("com.example.tvlauncher.PAUSE"));
        } else if (action.contains("GetTransportInfo")) {
            return soap("GetTransportInfo", AVTRANSPORT_TYPE,
                    "<CurrentTransportState>" + transportState + "</CurrentTransportState>"
                            + "<CurrentTransportStatus>OK</CurrentTransportStatus>"
                            + "<CurrentSpeed>1</CurrentSpeed>");
        }
        return soap(action.substring(action.indexOf('#') + 1), AVTRANSPORT_TYPE, "");
    }

    private String handleRendering(String action, String body) {
        if (action.contains("SetVolume")) {
            String v = tagValue(body, "DesiredVolume");
            if (v.length() > 0) {
                try { volume = Integer.parseInt(v); } catch (Exception ignored) {}
            }
            sendBroadcast(new Intent("com.example.tvlauncher.VOLUME").putExtra("volume", volume));
        } else if (action.contains("GetVolume")) {
            return soap("GetVolume", RENDERING_TYPE, "<CurrentVolume>" + volume + "</CurrentVolume>");
        }
        return soap(action.substring(action.indexOf('#') + 1), RENDERING_TYPE, "");
    }

    private static String soap(String action, String serviceType, String extra) {
        return "<?xml version=\"1.0\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><u:" + action + "Response xmlns:u=\"" + serviceType + "\">"
                + extra
                + "</u:" + action + "Response></s:Body></s:Envelope>";
    }

    private static String headerValue(String msg, String key) {
        String[] lines = msg.split("\r?\n");
        for (String l : lines) {
            int idx = l.indexOf(':');
            if (idx > 0 && l.substring(0, idx).trim().equalsIgnoreCase(key)) {
                return l.substring(idx + 1).trim();
            }
        }
        return null;
    }

    private static String tagValue(String body, String tag) {
        int idx = body.indexOf(tag + ">");
        if (idx < 0) return "";
        int start = body.indexOf('>', idx) + 1;
        int end = body.indexOf("</", start);
        if (end < 0) return "";
        return body.substring(start, end).trim();
    }

    private String describeXml() {
        return "<?xml version=\"1.0\"?>"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion>"
                + "<URLBase>http://" + localIp + ":" + PORT + "</URLBase>"
                + "<device>"
                + "<deviceType>" + DEVICE_TYPE + "</deviceType>"
                + "<friendlyName>悦盒桌面</friendlyName>"
                + "<manufacturer>Huawei</manufacturer>"
                + "<modelName>EC6108V9C</modelName>"
                + "<UDN>" + udn + "</UDN>"
                + "<serviceList>"
                + "<service><serviceType>" + AVTRANSPORT_TYPE + "</serviceType>"
                + "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>"
                + "<SCPDURL>/AVTransport/scpd.xml</SCPDURL>"
                + "<controlURL>/AVTransport/control</controlURL>"
                + "<eventSubURL>/AVTransport/event</eventSubURL></service>"
                + "<service><serviceType>" + RENDERING_TYPE + "</serviceType>"
                + "<serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>"
                + "<SCPDURL>/RenderingControl/scpd.xml</SCPDURL>"
                + "<controlURL>/RenderingControl/control</controlURL>"
                + "<eventSubURL>/RenderingControl/event</eventSubURL></service>"
                + "</serviceList>"
                + "</device></root>";
    }

    private static String scpdXml(boolean rendering) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\"?><scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">");
        sb.append("<specVersion><major>1</major><minor>0</minor></specVersion><actionList>");
        String[] actions = rendering
                ? new String[]{"SetVolume", "GetVolume"}
                : new String[]{"SetAVTransportURI", "Play", "Stop", "Pause", "GetTransportInfo"};
        for (String a : actions) {
            sb.append("<action><name>").append(a).append("</name><argumentList/></action>");
        }
        sb.append("</actionList><serviceStateTable/></scpd>");
        return sb.toString();
    }
}
