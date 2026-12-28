package com.firth.frame.upload;

import com.firth.frame.data.LocalPhotoStore;
import com.firth.frame.render.ImageCacheManager;

import org.json.JSONObject;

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
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny embedded HTTP server that runs ONLY while the TV's QR upload screen is open.
 * Lets any phone on the same Wi-Fi upload, rotate, delete, and organize family photos into albums.
 */
public final class PhotoUploadServer {

    public interface Listener {
        void onPhotosChanged(int newCount);
    }

    private final LocalPhotoStore store;
    private final ImageCacheManager imageCache;
    private final Listener listener;
    private final String sessionToken;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final java.util.Set<Socket> activeSockets = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private ServerSocket serverSocket;
    private volatile boolean running;
    private int port;

    public PhotoUploadServer(LocalPhotoStore store, ImageCacheManager imageCache, Listener listener) {
        this.store = store;
        this.imageCache = imageCache;
        this.listener = listener;
        byte[] rnd = new byte[12];
        new java.security.SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(24);
        for (byte b : rnd) sb.append(String.format(Locale.US, "%02x", b));
        this.sessionToken = sb.toString();
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public int start() throws Exception {
        String ip = getLocalIpv4Address();
        InetAddress bindAddr = ip != null ? InetAddress.getByName(ip) : null;
        try {
            serverSocket = bindAddr != null ? new ServerSocket(8787, 16, bindAddr) : new ServerSocket(8787);
        } catch (Exception e) {
            serverSocket = bindAddr != null ? new ServerSocket(0, 16, bindAddr) : new ServerSocket(0);
        }
        port = serverSocket.getLocalPort();
        running = true;
        executor.execute(() -> {
            while (running) {
                try {
                    Socket client = serverSocket.accept();
                    activeSockets.add(client);
                    executor.execute(() -> {
                        try {
                            handleClient(client);
                        } finally {
                            activeSockets.remove(client);
                        }
                    });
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
        synchronized (activeSockets) {
            for (Socket s : activeSockets) {
                try {
                    s.close();
                } catch (Exception ignored) {}
            }
            activeSockets.clear();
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
            int qIdx = fullPath.indexOf('?');
            String path = qIdx >= 0 ? fullPath.substring(0, qIdx) : fullPath;
            String query = qIdx >= 0 ? fullPath.substring(qIdx + 1) : "";

            int contentLength = 0;
            String tokenHeader = null;
            String header;
            while ((header = readLine(rawIn)) != null && !header.isEmpty()) {
                String lower = header.toLowerCase(Locale.US);
                if (lower.startsWith("content-length:")) {
                    try {
                        contentLength = Integer.parseInt(header.substring(15).trim());
                    } catch (NumberFormatException ignored) {}
                } else if (lower.startsWith("x-firth-token:")) {
                    tokenHeader = header.substring(14).trim();
                }
            }

            boolean isMutating = "POST".equals(method) || "DELETE".equals(method);
            if (isMutating && !sessionToken.equals(tokenHeader != null ? tokenHeader : queryParam(query, "token"))) {
                sendNoCacheResponse(out, "403 Forbidden", "application/json",
                        "{\"ok\":false,\"error\":\"Invalid upload session. Re-scan QR code.\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }

            if ("GET".equals(method) && "/".equals(path)) {
                sendResponse(out, "200 OK", "text/html; charset=utf-8",
                        buildUploadHtml(sessionToken).getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/upload".equals(path)) {
                if (contentLength <= 0) {
                    sendResponse(out, "400 Bad Request", "application/json",
                            "{\"ok\":false,\"error\":\"Empty upload\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                try {
                    String albumId = queryParam(query, "album");
                    BoundedInputStream bounded = new BoundedInputStream(rawIn, contentLength);
                    store.saveUploadedImage(bounded, albumId);
                    if (listener != null) listener.onPhotosChanged(store.count());
                    sendNoCacheResponse(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    String err = e.getMessage() != null ? e.getMessage().replace("\"", "'") : "Upload failed";
                    sendNoCacheResponse(out, "500 Internal Server Error", "application/json",
                            ("{\"ok\":false,\"error\":\"" + err + "\"}").getBytes(StandardCharsets.UTF_8));
                }
            } else if ("GET".equals(method) && "/stats".equals(path)) {
                int count = store.count();
                double mb = store.getTotalStorageBytes() / (1024.0 * 1024.0);
                String json = String.format(Locale.US,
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
            } else if ("GET".equals(method) && "/albums".equals(path)) {
                sendNoCacheResponse(out, "200 OK", "application/json",
                        store.getAlbumsJson().getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/albums".equals(path)) {
                String body = readBodyString(rawIn, contentLength);
                String name = new JSONObject(body).optString("name", "");
                String id = store.createAlbum(name);
                if (id == null) {
                    sendNoCacheResponse(out, "400 Bad Request", "application/json",
                            "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                } else {
                    sendNoCacheResponse(out, "200 OK", "application/json",
                            ("{\"ok\":true,\"id\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8));
                }
            } else if ("POST".equals(method) && "/delete-batch".equals(path)) {
                String body = readBodyString(rawIn, contentLength);
                org.json.JSONArray arr = new JSONObject(body).optJSONArray("photos");
                int deleted = 0;
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String fn = arr.optString(i, "");
                        File f = store.getPhotoFile(fn);
                        if (f != null && imageCache != null) {
                            imageCache.evictUrl("file://" + f.getAbsolutePath());
                        }
                        if (store.deletePhoto(fn)) deleted++;
                    }
                }
                if (listener != null) listener.onPhotosChanged(store.count());
                sendNoCacheResponse(out, "200 OK", "application/json",
                        ("{\"ok\":true,\"deleted\":" + deleted + "}").getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/move".equals(path)) {
                String body = readBodyString(rawIn, contentLength);
                JSONObject j = new JSONObject(body);
                String fromId = j.optString("from", "");
                String toId = j.optString("to", "");
                String fn = j.optString("photo", "");
                boolean ok = store.movePhoto(fromId, toId, fn);
                sendNoCacheResponse(out, ok ? "200 OK" : "400 Bad Request", "application/json",
                        (ok ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
            } else if (path.startsWith("/albums/")) {
                handleAlbumSubpath(method, path.substring("/albums/".length()), rawIn, contentLength, out);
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

    private void handleAlbumSubpath(
            String method, String rest, InputStream rawIn, int contentLength, OutputStream out) throws Exception {
        String[] segs = rest.split("/");
        if (segs.length == 1 && "DELETE".equals(method)) {
            boolean ok = store.deleteAlbum(segs[0]);
            sendNoCacheResponse(out, ok ? "200 OK" : "404 Not Found", "application/json",
                    (ok ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
        } else if (segs.length == 2 && "POST".equals(method) && "rename".equals(segs[1])) {
            String body = readBodyString(rawIn, contentLength);
            String name = new JSONObject(body).optString("name", "");
            boolean ok = store.renameAlbum(segs[0], name);
            sendNoCacheResponse(out, ok ? "200 OK" : "400 Bad Request", "application/json",
                    (ok ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
        } else if (segs.length == 3 && "photo".equals(segs[1])) {
            boolean ok;
            if ("POST".equals(method)) {
                ok = store.addPhotoToAlbum(segs[0], segs[2]);
            } else if ("DELETE".equals(method)) {
                ok = store.removePhotoFromAlbum(segs[0], segs[2]);
            } else {
                ok = false;
            }
            sendNoCacheResponse(out, ok ? "200 OK" : "400 Bad Request", "application/json",
                    (ok ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
        } else {
            sendNoCacheResponse(out, "404 Not Found", "application/json",
                    "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String queryParam(String query, String key) {
        if (query == null || query.isEmpty()) return null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && key.equals(pair.substring(0, eq))) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }

    private static String readBodyString(InputStream in, int length) throws Exception {
        if (length <= 0 || length > 8192) return "{}";
        byte[] buf = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(buf, read, length - read);
            if (n < 0) break;
            read += n;
        }
        return new String(buf, 0, read, StandardCharsets.UTF_8);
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

    private static String buildUploadHtml(String token) {
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Firth Frame Upload</title>"
                + "<style>"
                + "body{font-family:-apple-system,system-ui,sans-serif;background:#141413;color:#F5F2EB;margin:0;padding:18px;text-align:center}"
                + "h1{font-family:Georgia,serif;color:#E5C17B;margin:4px 0}"
                + "p{color:#B8B2A6;margin:4px 0 14px;font-size:14px}"
                + ".pills{display:flex;flex-wrap:wrap;gap:8px;justify-content:center;margin:10px 0 12px}"
                + ".pill{background:#22211F;border:1px solid #444;color:#F5F2EB;border-radius:20px;padding:7px 14px;font-size:14px}"
                + ".pill.active{background:#E5C17B;color:#141413;border-color:#E5C17B;font-weight:700}"
                + ".pill.new{border-style:dashed;color:#E5C17B}"
                + ".album-actions{display:flex;gap:8px;justify-content:center;margin:0 0 12px}"
                + ".btn{display:inline-block;background:#E5C17B;color:#141413;font-weight:700;font-size:16px;padding:12px 26px;border-radius:26px;cursor:pointer}"
                + "#status{margin:12px 0 4px;font-size:14px;color:#7FB088;min-height:20px}"
                + "#stats{color:#B8B2A6;font-size:13px;margin-bottom:10px}"
                + ".grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(145px,1fr));gap:12px;margin-top:12px}"
                + ".card{background:#22211F;border-radius:10px;overflow:hidden;padding-bottom:8px;border:2px solid transparent;position:relative}"
                + ".card.sel{border-color:#E5C17B}"
                + ".chk{position:absolute;top:6px;right:6px;width:24px;height:24px;border-radius:12px;background:rgba(20,20,19,0.75);border:2px solid #F5F2EB;color:#141413;font-weight:700;font-size:14px;line-height:20px}"
                + ".card.sel .chk{background:#E5C17B;border-color:#E5C17B}"
                + ".danger{background:#B84A39;border-color:#B84A39;color:#F5F2EB;font-weight:700}"
                + ".card img{width:100%;height:100px;object-fit:cover;display:block}"
                + ".acts{display:flex;flex-wrap:wrap;gap:4px;justify-content:center;padding:6px 4px 0}"
                + ".mini{background:none;border:1px solid #555;color:#F5F2EB;border-radius:12px;padding:4px 9px;font-size:12px}"
                + ".mini.on{background:#7FB088;color:#141413;border-color:#7FB088;font-weight:700}"
                + ".picker{padding:6px 6px 2px;display:flex;flex-wrap:wrap;gap:4px;justify-content:center;border-top:1px solid #333;margin-top:6px}"
                + "</style></head><body>"
                + "<h1>Firth Frame</h1>"
                + "<p>Send &amp; organize family photos on the TV</p>"
                + "<div id='pills' class='pills'></div>"
                + "<div id='albumActs' class='album-actions'></div>"
                + "<label class='btn' id='uploadLabel'>Choose Photos<input id='pick' type='file' accept='image/*' multiple hidden></label>"
                + "<div id='status'></div>"
                + "<div id='stats'></div>"
                + "<div id='grid' class='grid'></div>"
                + "<script>"
                + "let allPhotos=[],albums=[],activeView='__all__',openPicker=null,selectMode=false,selected=new Set();"
                + "const TOK='" + token + "';"
                + "function api(url,opts){opts=opts||{};opts.headers=Object.assign({},opts.headers||{},{'X-Firth-Token':TOK});return fetch(url,opts);}"
                + "function getUnassigned(){const used=new Set();albums.forEach(a=>a.photos.forEach(p=>used.add(p)));return allPhotos.filter(p=>!used.has(p));}"
                + "async function load(){"
                + "const [sr,lr,ar]=await Promise.all([fetch('/stats'),fetch('/list'),fetch('/albums')]);"
                + "const s=await sr.json();allPhotos=await lr.json();albums=(await ar.json()).albums||[];"
                + "if(activeView!=='__all__' && activeView!=='__unassigned__' && !albums.find(a=>a.id===activeView)) activeView='__all__';"
                + "document.getElementById('stats').textContent=`${s.count} / ${s.max} photos • ${s.mb} MB used on TV`;"
                + "renderPills();renderGrid();}"
                + "function renderPills(){"
                + "const p=document.getElementById('pills');p.innerHTML='';const unassigned=getUnassigned();"
                + "const all=document.createElement('button');all.className='pill'+(activeView==='__all__'?' active':'');all.textContent=`All Photos (${allPhotos.length})`;all.onclick=()=>{activeView='__all__';openPicker=null;renderPills();renderGrid();};p.appendChild(all);"
                + "const un=document.createElement('button');un.className='pill'+(activeView==='__unassigned__'?' active':'');un.textContent=`Unassigned (${unassigned.length})`;un.onclick=()=>{activeView='__unassigned__';openPicker=null;renderPills();renderGrid();};p.appendChild(un);"
                + "albums.forEach(a=>{const b=document.createElement('button');b.className='pill'+(activeView===a.id?' active':'');b.textContent=`${a.name} (${a.photos.length})`;b.onclick=()=>{activeView=a.id;openPicker=null;renderPills();renderGrid();};p.appendChild(b);});"
                + "const nb=document.createElement('button');nb.className='pill new';nb.textContent='+ New Album';nb.onclick=createAlbum;p.appendChild(nb);"
                + "const act=document.getElementById('albumActs');act.innerHTML='';"
                + "const lbl=document.getElementById('uploadLabel');"
                + "const cur=albums.find(a=>a.id===activeView);"
                + "lbl.style.display=selectMode?'none':'inline-block';"
                + "lbl.childNodes[0].textContent=cur?`Add Photos to ${cur.name}`:'Choose Photos';"
                + "if(selectMode){"
                + "const sa=document.createElement('button');sa.className='mini';sa.textContent='Select All';sa.onclick=selectAllVisible;act.appendChild(sa);"
                + "const db=document.createElement('button');db.className='mini danger';db.textContent=`Delete Selected (${selected.size})`;db.disabled=!selected.size;db.onclick=deleteSelected;act.appendChild(db);"
                + "const dn=document.createElement('button');dn.className='mini';dn.textContent='Done';dn.onclick=()=>{selectMode=false;selected.clear();renderPills();renderGrid();};act.appendChild(dn);"
                + "}else{"
                + "if(allPhotos.length){const cu=document.createElement('button');cu.className='mini';cu.textContent='Clean Up';cu.onclick=()=>{selectMode=true;openPicker=null;selected.clear();renderPills();renderGrid();};act.appendChild(cu);}"
                + "if(cur){const rn=document.createElement('button');rn.className='mini';rn.textContent='Rename Album';rn.onclick=()=>renameAlbum(cur);act.appendChild(rn);"
                + "const dl=document.createElement('button');dl.className='mini';dl.textContent='Delete Album';dl.onclick=()=>deleteAlbum(cur);act.appendChild(dl);}}}"
                + "function currentList(){const cur=albums.find(a=>a.id===activeView);return cur?cur.photos:(activeView==='__unassigned__'?getUnassigned():allPhotos);}"
                + "function selectAllVisible(){const list=currentList();if(selected.size===list.length){selected.clear();}else{list.forEach(n=>selected.add(n));}renderPills();renderGrid();}"
                + "function renderGrid(){"
                + "const g=document.getElementById('grid');g.innerHTML='';const t=Date.now();"
                + "const cur=albums.find(a=>a.id===activeView);"
                + "const list=currentList();"
                + "if(!list.length){g.innerHTML=`<p style='grid-column:1/-1'>${cur?'No photos in this album yet. Tap Add Photos above or move from Unassigned.':(activeView==='__unassigned__'?'Every photo is in an album!':'No photos uploaded yet.')}</p>`;return;}"
                + "list.forEach(n=>{const d=document.createElement('div');const isSel=selectMode&&selected.has(n);d.className='card'+(isSel?' sel':'');"
                + "if(selectMode){d.onclick=()=>{if(selected.has(n))selected.delete(n);else selected.add(n);renderPills();renderGrid();};"
                + "d.innerHTML=`<img src='/photo/${n}?t=${t}' loading='lazy'><div class='chk'>${isSel?'✓':''}</div>`;g.appendChild(d);return;}"
                + "let h=`<img src='/photo/${n}?t=${t}' loading='lazy'><div class='acts'>`;"
                + "h+=`<button class='mini' onclick=\"rot('${n}')\">Rotate</button>`;"
                + "if(albums.length||cur){h+=`<button class='mini' onclick=\"openPicker=openPicker==='${n}'?null:'${n}';renderGrid();\">${cur?'Move':'Albums'}</button>`;}"
                + "h+=`<button class='mini' onclick=\"del('${n}')\">Delete</button></div>`;"
                + "if(openPicker===n){h+=`<div class='picker'>`;"
                + "if(cur){h+=`<button class='mini' onclick=\"movePhoto('${cur.id}','','${n}')\">Unassigned</button>`;"
                + "albums.filter(a=>a.id!==cur.id).forEach(a=>{h+=`<button class='mini' onclick=\"movePhoto('${cur.id}','${a.id}','${n}')\">→ ${a.name}</button>`;});}"
                + "else{albums.forEach(a=>{const has=a.photos.includes(n);h+=`<button class='mini${has?' on':''}' onclick=\"toggleAlbum('${a.id}','${n}',${has})\">${has?'✓ ':''}${a.name}</button>`;});}"
                + "h+=`</div>`;}"
                + "d.innerHTML=h;g.appendChild(d);});}"
                + "async function createAlbum(){const name=prompt('New album name (e.g. Grandkids):');if(!name||!name.trim())return;"
                + "const r=await api('/albums',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:name.trim()})});"
                + "const j=await r.json();if(j.ok){activeView=j.id;load();}}"
                + "async function renameAlbum(a){const name=prompt('Rename album:',a.name);if(!name||!name.trim())return;"
                + "await api('/albums/'+a.id+'/rename',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:name.trim()})});load();}"
                + "async function deleteAlbum(a){if(!confirm(`Delete album \"${a.name}\"? Your photos will stay safe in Unassigned.`))return;"
                + "await api('/albums/'+a.id,{method:'DELETE'});activeView='__all__';load();}"
                + "async function movePhoto(from,to,n){await api('/move',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({from,to,photo:n})});openPicker=null;load();}"
                + "async function toggleAlbum(aid,n,has){await api(`/albums/${aid}/photo/${n}`,{method:has?'DELETE':'POST'});load();}"
                + "async function rot(n){await api('/rotate/'+n,{method:'POST'});load();}"
                + "async function deleteSelected(){const list=[...selected];if(!list.length)return;"
                + "if(!confirm(`Permanently delete ${list.length} selected photo${list.length===1?'':'s'} from the TV?`))return;"
                + "const r=await api('/delete-batch',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({photos:list})});"
                + "const j=await r.json();selected.clear();selectMode=false;"
                + "document.getElementById('status').textContent=`Deleted ${j.deleted||list.length} photo(s).`;load();}"
                + "async function del(n){if(!confirm('Delete this photo from the TV?'))return;await api('/photo/'+n,{method:'DELETE'});load();}"
                + "document.getElementById('pick').addEventListener('change',async e=>{const files=[...e.target.files];"
                + "const cur=albums.find(a=>a.id===activeView);"
                + "const st=document.getElementById('status');let ok=0;let fail=0;let lastErr='';const q=cur?'?album='+cur.id:'';"
                + "for(let i=0;i<files.length;i++){st.textContent=`Sending ${i+1} of ${files.length}...`;"
                + "try{const res=await api('/upload'+q,{method:'POST',body:files[i]});if(res.ok)ok++;else{fail++;try{const j=await res.json();if(j.error)lastErr=j.error;}catch{}}}catch{fail++;lastErr='Connection dropped';}}"
                + "st.textContent=fail?`Added ${ok} photo(s). ${fail} failed${lastErr?' ('+lastErr+')':''}.`:`Done! Added ${ok} photo${ok===1?'':'s'} to the TV.`;e.target.value='';load();});"
                + "load();</script></body></html>";
    }
}
