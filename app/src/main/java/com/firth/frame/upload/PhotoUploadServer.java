package com.firth.frame.upload;

import com.firth.frame.data.LocalPhotoStore;
import com.firth.frame.render.ImageCacheManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny embedded HTTP server that runs ONLY while the TV's QR upload screen is open.
 * Lets any phone on the same Wi-Fi send photos straight to Firth Frame with zero setup.
 */
public final class PhotoUploadServer {

    public interface Listener {
        void onPhotosChanged(int newCount);
    }

    private final LocalPhotoStore store;
    private final ImageCacheManager imageCache;
    private final Listener listener;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private ServerSocket serverSocket;
    private volatile boolean running;
    private int port;

    public PhotoUploadServer(LocalPhotoStore store, ImageCacheManager imageCache, Listener listener) {
        this.store = store;
        this.imageCache = imageCache;
        this.listener = listener;
    }

    public int start() throws Exception {
        try {
            serverSocket = new ServerSocket(8787);
        } catch (Exception e) {
            serverSocket = new ServerSocket(0);
        }
        port = serverSocket.getLocalPort();
        running = true;
        executor.execute(() -> {
            while (running) {
                try {
                    Socket client = serverSocket.accept();
                    executor.execute(() -> handleClient(client));
                } catch (Exception ignored) {
                    if (!running) break;
                }
            }
        });
        return port;
    }

    public void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Exception ignored) {}
        }
        executor.shutdownNow();
    }

    public int getPort() {
        return port;
    }

    public static String getLocalIpv4Address() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             InputStream rawIn = new BufferedInputStream(s.getInputStream());
             OutputStream out = new BufferedOutputStream(s.getOutputStream())) {

            String requestLine = readLine(rawIn);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullPath = parts[1];
            String path = fullPath.contains("?") ? fullPath.substring(0, fullPath.indexOf('?')) : fullPath;

            int contentLength = 0;
            String header;
            while ((header = readLine(rawIn)) != null && !header.isEmpty()) {
                if (header.toLowerCase().startsWith("content-length:")) {
                    try {
                        contentLength = Integer.parseInt(header.substring(15).trim());
                    } catch (NumberFormatException ignored) {}
                }
            }

            if ("GET".equals(method) && "/".equals(path)) {
                sendResponse(out, "200 OK", "text/html; charset=utf-8", buildUploadHtml().getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/upload".equals(path)) {
                if (contentLength <= 0) {
                    sendResponse(out, "400 Bad Request", "application/json",
                            "{\"ok\":false,\"error\":\"Empty upload\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                try {
                    BoundedInputStream bounded = new BoundedInputStream(rawIn, contentLength);
                    store.saveUploadedImage(bounded);
                    if (listener != null) listener.onPhotosChanged(store.count());
                    sendResponse(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    String err = e.getMessage() != null ? e.getMessage().replace("\"", "'") : "Upload failed";
                    sendResponse(out, "500 Internal Server Error", "application/json",
                            ("{\"ok\":false,\"error\":\"" + err + "\"}").getBytes(StandardCharsets.UTF_8));
                }
            } else if ("GET".equals(method) && "/stats".equals(path)) {
                int count = store.count();
                double mb = store.getTotalStorageBytes() / (1024.0 * 1024.0);
                String json = String.format(java.util.Locale.US,
                        "{\"count\":%d,\"max\":%d,\"mb\":\"%.1f\"}",
                        count, LocalPhotoStore.getMaxPhotos(), mb);
                sendNoCacheResponse(out, "200 OK", "application/json", json.getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && "/list".equals(path)) {
                List<File> files = store.listPhotoFiles();
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < files.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append('"').append(files.get(i).getName()).append('"');
                }
                sb.append(']');
                sendNoCacheResponse(out, "200 OK", "application/json", sb.toString().getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && path.startsWith("/photo/")) {
                String name = path.substring("/photo/".length());
                File f = store.getPhotoFile(name);
                if (f == null) {
                    sendResponse(out, "404 Not Found", "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                sendFile(out, "image/jpeg", f);
            } else if ("POST".equals(method) && path.startsWith("/rotate/")) {
                String name = path.substring("/rotate/".length());
                File f = store.getPhotoFile(name);
                boolean ok = store.rotatePhoto90(name);
                if (ok && f != null && imageCache != null) {
                    imageCache.evictUrl("file://" + f.getAbsolutePath());
                }
                sendNoCacheResponse(out, ok ? "200 OK" : "404 Not Found", "application/json",
                        (ok ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
            } else if ("DELETE".equals(method) && path.startsWith("/photo/")) {
                String name = path.substring("/photo/".length());
                File f = store.getPhotoFile(name);
                if (f != null && imageCache != null) {
                    imageCache.evictUrl("file://" + f.getAbsolutePath());
                }
                store.deletePhoto(name);
                if (listener != null) listener.onPhotosChanged(store.count());
                sendResponse(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
            } else {
                sendResponse(out, "404 Not Found", "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b == -1 && buf.size() == 0) return null;
        return buf.toString("UTF-8");
    }

    private static void sendResponse(OutputStream out, String status, String contentType, byte[] body) throws Exception {
        String headers = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static void sendNoCacheResponse(OutputStream out, String status, String contentType, byte[] body) throws Exception {
        String headers = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static void sendFile(OutputStream out, String contentType, File file) throws Exception {
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + file.length() + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int len;
            while ((len = fis.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
        }
        out.flush();
    }

    private static final class BoundedInputStream extends InputStream {
        private final InputStream in;
        private int remaining;

        BoundedInputStream(InputStream in, int length) {
            this.in = in;
            this.remaining = length;
        }

        @Override
        public int read() throws java.io.IOException {
            if (remaining <= 0) return -1;
            int b = in.read();
            if (b != -1) remaining--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (remaining <= 0) return -1;
            int toRead = Math.min(len, remaining);
            int n = in.read(b, off, toRead);
            if (n > 0) remaining -= n;
            return n;
        }
    }

    private static String buildUploadHtml() {
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Firth Frame Upload</title>"
                + "<style>"
                + "body{font-family:-apple-system,system-ui,sans-serif;background:#141413;color:#F5F2EB;margin:0;padding:20px;text-align:center}"
                + "h1{font-family:Georgia,serif;color:#E5C17B;margin:6px 0}"
                + "p{color:#B8B2A6;margin:4px 0 20px}"
                + ".btn{display:inline-block;background:#E5C17B;color:#141413;font-weight:700;font-size:17px;padding:14px 28px;border-radius:28px;cursor:pointer}"
                + "#status{margin:16px 0;font-size:15px;color:#7FB088;min-height:22px}"
                + ".grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(130px,1fr));gap:12px;margin-top:20px}"
                + ".card{background:#22211F;border-radius:10px;overflow:hidden;padding-bottom:8px}"
                + ".card img{width:100%;height:96px;object-fit:cover;display:block}"
                + ".del{margin-top:6px;margin-left:4px;background:none;border:1px solid #555;color:#F5F2EB;border-radius:12px;padding:4px 10px;font-size:12px}"
                + "</style></head><body>"
                + "<h1>Firth Frame</h1>"
                + "<p>Send photos straight to the TV</p>"
                + "<label class='btn'>Choose Photos<input id='pick' type='file' accept='image/*' multiple hidden></label>"
                + "<div id='status'></div>"
                + "<div id='stats' style='color:#B8B2A6;font-size:13px;margin-bottom:8px'></div>"
                + "<div id='grid' class='grid'></div>"
                + "<script>"
                + "async function load(){try{const sr=await fetch('/stats');const s=await sr.json();"
                + "document.getElementById('stats').textContent=`${s.count} / ${s.max} photos • ${s.mb} MB used on TV`;}catch{}"
                + "const r=await fetch('/list');const arr=await r.json();const g=document.getElementById('grid');g.innerHTML='';const t=Date.now();"
                + "arr.forEach(n=>{const d=document.createElement('div');d.className='card';"
                + "d.innerHTML=`<img src='/photo/${n}?t=${t}' loading='lazy'><button class='del' onclick=\"rot('${n}')\">Rotate</button><button class='del' onclick=\"del('${n}')\">Remove</button>`;g.appendChild(d);});}"
                + "async function rot(n){await fetch('/rotate/'+n,{method:'POST'});load();}"
                + "async function del(n){await fetch('/photo/'+n,{method:'DELETE'});load();}"
                + "document.getElementById('pick').addEventListener('change',async e=>{const files=[...e.target.files];"
                + "const st=document.getElementById('status');let ok=0;let fail=0;let lastErr='';for(let i=0;i<files.length;i++){"
                + "st.textContent=`Sending ${i+1} of ${files.length}...`;"
                + "try{const res=await fetch('/upload',{method:'POST',body:files[i]});if(res.ok)ok++;else{fail++;try{const j=await res.json();if(j.error)lastErr=j.error;}catch{}}}catch{fail++;lastErr='Connection dropped';}}"
                + "st.textContent=fail?`Added ${ok} photo(s). ${fail} failed${lastErr?' ('+lastErr+')':''}.`:`Done! Added ${ok} photo${ok===1?'':'s'} to the TV.`;e.target.value='';load();});"
                + "load();</script></body></html>";
    }
}
