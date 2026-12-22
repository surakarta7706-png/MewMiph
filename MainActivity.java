package com.liteshare;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;

public class MainActivity extends Activity {
    private static final int PORT = 8080;
    private final List<Uri> files = Collections.synchronizedList(new ArrayList<>());
    private String key;
    private ServerSocket server;
    private TextView info;
    private ImageView qr;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String abc = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        key = "";
        for (int i = 0; i < 6; i++) key += abc.charAt(r.nextInt(abc.length()));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        TextView title = new TextView(this);
        title.setText("\uD83D\uDC33\nLiteShare");
        title.setTextSize(34);
        title.setTextColor(0xFF3B3566);
        title.setGravity(android.view.Gravity.CENTER);
        title.setPadding(0, 0, 0, 48);
        root.addView(title);
        Button pick = new Button(this);
        pick.setText("Choose files to share");
        pick.setAllCaps(false);
        pick.setTextSize(18);
        pick.setTextColor(0xFFFFFFFF);
        pick.setBackground(round(0xFF7466C4, 0xAAFFFFFF));
        pick.setOnClickListener(v -> startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1));
        info = new TextView(this);
        info.setTextSize(18);
        info.setTextIsSelectable(true);
        root.addView(pick);
        info.setTextColor(0xFF3B3566);
        info.setPadding(48, 24, 48, 48);
        info.setBackground(round(0x88FFFFFF, 0xDDFFFFFF));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = 48;
        root.addView(info, lp);
        qr = new ImageView(this);
        root.addView(qr, new LinearLayout.LayoutParams(-1, -2));
        qr.setAdjustViewBounds(true);
        qr.setPadding(0, 32, 0, 32);
        Button scan = new Button(this);
        scan.setText("Scan QR");
        scan.setAllCaps(false);
        scan.setTextColor(0xFFFFFFFF);
        scan.setBackground(round(0xFF7466C4, 0xAAFFFFFF));
        scan.setOnClickListener(v -> com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this)
            .startScan()
            .addOnSuccessListener(code -> {
                String url = code.getRawValue();
                if (url != null && url.startsWith("http://"))
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                else Toast.makeText(this, "Not a LiteShare code", Toast.LENGTH_LONG).show();
            })
            .addOnFailureListener(e -> Toast.makeText(this, "Scanner not ready, try again", Toast.LENGTH_LONG).show()));
        root.addView(scan);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        scroll.setFillViewport(true);
        scroll.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            new int[]{0xFFBDEBFF, 0xFFE4D4FF, 0xFFFFD6EA}));
        setContentView(scroll);
        show();
        new Thread(this::serve).start();
    }

    private android.graphics.drawable.GradientDrawable round(int fill, int edge) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(64);
        g.setStroke(3, edge);
        return g;
    }

    private void show() {
        StringBuilder s = new StringBuilder("\n1. Connect both phones to the same Wi-Fi or hotspot.\n"
            + "2. On the other phone, scan the QR code or type this address:\n\n");
        String best = null;
        boolean wifi = false;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        String url = "http://" + a.getHostAddress() + ":" + PORT + "/" + key;
                        s.append(url).append('\n');
                        boolean w = n.getName().matches("(wlan|swlan|ap|softap).*");
                        if (best == null || (w && !wifi)) { best = url; wifi = w; }
                    }
        } catch (SocketException e) { s.append("No network found\n"); }
        s.append("\nFiles selected: ").append(files.size()).append("\nKeep this app open while sharing.");
        info.setText(s);
        qr.setImageBitmap(best == null ? null : code(best));
    }

    private android.graphics.Bitmap code(String text) {
        try {
            com.google.zxing.common.BitMatrix m = new com.google.zxing.qrcode.QRCodeWriter()
                .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 600, 600);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(600, 600,
                android.graphics.Bitmap.Config.RGB_565);
            for (int x = 0; x < 600; x++)
                for (int y = 0; y < 600; y++) bmp.setPixel(x, y, m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
            return bmp;
        } catch (com.google.zxing.WriterException e) { return null; }
    }

    @Override protected void onResume() { super.onResume(); show(); }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        if (res != RESULT_OK || d == null) return;
        files.clear();
        ClipData c = d.getClipData();
        if (c != null) for (int i = 0; i < c.getItemCount(); i++) files.add(c.getItemAt(i).getUri());
        else files.add(d.getData());
        show();
    }

    private void serve() {
        try {
            server = new ServerSocket(PORT);
            while (true) {
                Socket s = server.accept();
                new Thread(() -> handle(s)).start();
            }
        } catch (IOException e) {
            if (server == null) runOnUiThread(() -> info.setText("Could not start: port 8080 is busy."));
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') s.append((char) c);
            if (s.length() > 8192) throw new IOException("Header too long");
        }
        return s.toString();
    }

    private void handle(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String[] req = line(in).split(" ");
            long length = 0;
            String h;
            while (!(h = line(in)).isEmpty())
                if (h.toLowerCase(Locale.ROOT).startsWith("content-length:"))
                    length = Long.parseLong(h.substring(15).trim());
            if (req.length < 2 || !req[1].startsWith("/" + key)) {
                head(out, "404 Not Found", "text/plain", 0, "");
                return;
            }
            String path = req[1].substring(key.length() + 1);
            if (req[0].equals("POST") && path.startsWith("/up?name=")) {
                save(in, URLDecoder.decode(path.substring(9), "UTF-8"), length);
                head(out, "200 OK", "text/plain", 0, "");
            } else if (path.startsWith("/f/")) {
                Uri u = files.get(Integer.parseInt(path.substring(3)));
                String name = URLEncoder.encode(meta(u)[0], "UTF-8").replace("+", "%20");
                long size = Long.parseLong(meta(u)[1]);
                try (InputStream f = getContentResolver().openInputStream(u)) {
                    head(out, "200 OK", "application/octet-stream", size,
                        "Content-Disposition: attachment; filename*=UTF-8''" + name + "\r\n");
                    copy(f, out, Long.MAX_VALUE);
                }
            } else {
                byte[] page = page().getBytes("UTF-8");
                head(out, "200 OK", "text/html; charset=utf-8", page.length, "");
                out.write(page);
            }
        } catch (Exception ignored) { }
    }

    private static void head(OutputStream out, String status, String type, long len, String extra) throws IOException {
        String h = "HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nConnection: close\r\n" + extra;
        if (len >= 0) h += "Content-Length: " + len + "\r\n";
        out.write((h + "\r\n").getBytes("US-ASCII"));
    }

    private static long copy(InputStream in, OutputStream out, long max) throws IOException {
        byte[] buf = new byte[65536];
        long done = 0;
        int n;
        while (done < max && (n = in.read(buf, 0, (int) Math.min(buf.length, max - done))) != -1) {
            out.write(buf, 0, n);
            done += n;
        }
        return done;
    }

    private String[] meta(Uri u) {
        String[] m = {"file", "-1"};
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), z = c.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && !c.isNull(n)) m[0] = c.getString(n);
                if (z >= 0 && !c.isNull(z)) m[1] = c.getString(z);
            }
        }
        return m;
    }

    private String page() {
        StringBuilder s = new StringBuilder("<meta name=viewport content='width=device-width'>"
            + "<style>body{font:18px sans-serif;margin:0;padding:20px;min-height:100vh;color:#3b3566;"
            + "background:linear-gradient(135deg,#bdebff,#e4d4ff,#ffd6ea)}"
            + "main{background:#fff8;border:1px solid #fff;border-radius:28px;padding:20px;"
            + "backdrop-filter:blur(12px);overflow-wrap:anywhere}a{display:block;background:#fffa;"
            + "border-radius:18px;padding:14px;color:#3b3566;text-decoration:none}"
            + "button{border:0;border-radius:20px;padding:12px 20px;background:#7466c4;color:#fff}</style>"
            + "<main><h2>\uD83D\uDC33 LiteShare</h2>");
        synchronized (files) {
            for (int i = 0; i < files.size(); i++)
                s.append("<p><a href='/").append(key).append("/f/").append(i).append("'>")
                 .append(android.text.TextUtils.htmlEncode(meta(files.get(i))[0])).append("</a></p>");
        }
        return s.append("<p><button onclick='location.reload()'>Refresh</button></p>"
            + "<h3>Send to the host phone</h3><input type=file id=f multiple><p id=m></p><script>"
            + "f.onchange=async()=>{try{for(const x of f.files){m.textContent='Sending '+x.name;"
            + "const r=await fetch('/").append(key).append("/up?name='+encodeURIComponent(x.name),{method:'POST',body:x});"
            + "if(!r.ok)throw 0}m.textContent='Done'}catch(e){m.textContent='Failed, try again'}}</script>").toString();
    }

    private void save(InputStream in, String name, long length) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        ContentResolver cr = getContentResolver();
        Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        boolean ok = false;
        try (OutputStream out = cr.openOutputStream(u)) {
            ok = copy(in, out, length) == length;
        } finally {
            if (!ok) cr.delete(u, null, null);
        }
        if (!ok) throw new IOException("Incomplete");
        v.clear();
        v.put(MediaStore.Downloads.IS_PENDING, 0);
        cr.update(u, v, null, null);
        runOnUiThread(() -> Toast.makeText(this, "Saved to Downloads: " + name, Toast.LENGTH_LONG).show());
    }

    @Override protected void onDestroy() {
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }
}
