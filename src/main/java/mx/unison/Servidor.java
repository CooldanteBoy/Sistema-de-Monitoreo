package mx.unison;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.Base64;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

public class Servidor {

    private static final String DB_URL = "jdbc:sqlite:monitorBD.db";
    private static final int PORT = 5000;
    private static final int ENC_KEY = 123;

    private static final String LOG_FILE = "servidor.log";
    private static PrintWriter logWriter;

    private static final Gson gson = new Gson();

    static {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            System.err.println("No se encontró el driver SQLite. Agrega sqlite-jdbc al classpath.");
        }
        try {
            logWriter = new PrintWriter(new FileWriter(LOG_FILE, true), true);
        } catch (IOException e) {
            System.err.println("[SERVIDOR] No se pudo abrir el archivo de log: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        initDB();
        startServer();
    }


    public static synchronized void log(String msg) {
        String full = "[" + LocalDateTime.now() + "] " + msg;
        System.out.println(full);
        if (logWriter != null) {
            logWriter.println(full);
        }
    }

    // ---------- Inicializar BD ----------

    private static void initDB() {
        try (Connection conn = DriverManager.getConnection(DB_URL)) {
            String sql = """
                    CREATE TABLE IF NOT EXISTS datos_sensor (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        fecha_de_captura TEXT NOT NULL,
                        hora_de_captura TEXT NOT NULL
                    )
                    """;
            try (Statement st = conn.createStatement()) {
                st.execute(sql);
            }
            log("[DB] Tabla lista.");
        } catch (SQLException e) {
            log("[DB] Error creando tabla: " + e.getMessage());
        }
    }

    // ---------- Servidor principal ----------

    private static void startServer() {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            log("[SERVIDOR] Escuchando en puerto " + PORT);

            while (true) {
                Socket client = serverSocket.accept();
                log("[SERVIDOR] Nuevo cliente desde " + client.getInetAddress());
                new ClientHandler(client).start();
            }
        } catch (IOException e) {
            log("[SERVIDOR] Error en el server: " + e.getMessage());
        }
    }

    // ---------- Encriptación simple (XOR + Base64) ----------

    private static byte[] xorEncrypt(byte[] data) {
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) (data[i] ^ ENC_KEY);
        }
        return out;
    }

    public static String encryptText(String text) {
        byte[] encrypted = xorEncrypt(text.getBytes());
        return Base64.getEncoder().encodeToString(encrypted);
    }

    public static String decryptText(String text) throws IllegalArgumentException {
        byte[] raw = Base64.getDecoder().decode(text);
        byte[] decrypted = xorEncrypt(raw);
        return new String(decrypted);
    }

    // ---------- Manejo de un cliente ----------

    private static class ClientHandler extends Thread {
        private final Socket socket;

        public ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (Connection connDB = DriverManager.getConnection(DB_URL);
                 BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                 BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()))) {

                log("[SERVIDOR] Conexión DB abierta para cliente");

                String line;
                while ((line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;

                    Map<String, Object> request;
                    try {
                        String json = decryptText(line);
                        request = gson.fromJson(json, new TypeToken<Map<String, Object>>(){}.getType());
                    } catch (Exception e) {
                        log("[SERVIDOR] Error al desencriptar/parsear: " + e.getMessage());
                        continue;
                    }

                    String type = (String) request.get("type");
                    Object payloadObj = request.get("payload");
                    Map<String, Object> payload = null;
                    if (payloadObj instanceof Map) {
                        payload = (Map<String, Object>) payloadObj;
                    }

                    Map<String, Object> response = new HashMap<>();

                    if ("insert".equals(type) && payload != null) {
                        handleInsert(connDB, payload);
                        response.put("type", "ack");
                        response.put("status", "ok");

                    } else if ("query".equals(type) && payload != null) {
                        List<Map<String, Object>> rows = handleQuery(connDB, payload);
                        response.put("type", "query_result");
                        response.put("rows", rows);

                    } else {
                        response.put("type", "error");
                        response.put("message", "Tipo de mensaje desconocido");
                    }

                    String respJson = gson.toJson(response);
                    String encrypted = encryptText(respJson);
                    out.write(encrypted);
                    out.newLine();
                    out.flush();
                }

            } catch (Exception e) {
                log("[SERVIDOR] Error con cliente: " + e.getMessage());
            } finally {
                try {
                    socket.close();
                } catch (IOException ignored) {}
                log("[SERVIDOR] Cliente desconectado");
            }
        }

        // ---------- INSERT ----------

        private void handleInsert(Connection conn, Map<String, Object> payload) {
            int x = ((Number) payload.get("x")).intValue();
            int y = ((Number) payload.get("y")).intValue();
            int z = ((Number) payload.get("z")).intValue();

            String fecha = (String) payload.get("fecha_de_captura");
            String hora = (String) payload.get("hora_de_captura");

            if (fecha == null || hora == null) {
                LocalDateTime now = LocalDateTime.now();
                fecha = now.toLocalDate().toString();
                hora = now.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            }

            String sql = """
                    INSERT INTO datos_sensor (x, y, z, fecha_de_captura, hora_de_captura)
                    VALUES (?, ?, ?, ?, ?)
                    """;

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.setString(4, fecha);
                ps.setString(5, hora);
                ps.executeUpdate();

                log("[DB] Insertado x=" + x + ", y=" + y + ", z=" + z +
                        ", fecha=" + fecha + ", hora=" + hora);
            } catch (SQLException e) {
                log("[DB] Error insertando: " + e.getMessage());
            }
        }

        // ---------- Histórico ----------

        private List<Map<String, Object>> handleQuery(Connection conn, Map<String, Object> payload) {
            String fechaInicio = (String) payload.get("fecha_inicio");
            String fechaFin = (String) payload.get("fecha_fin");
            String horaInicio = (String) payload.get("hora_inicio");
            String horaFin = (String) payload.get("hora_fin");

            StringBuilder where = new StringBuilder();
            List<String> params = new ArrayList<>();

            if (fechaInicio != null && !fechaInicio.isEmpty()) {
                where.append(where.length() == 0 ? " WHERE " : " AND ");
                where.append("fecha_de_captura >= ?");
                params.add(fechaInicio);
            }
            if (fechaFin != null && !fechaFin.isEmpty()) {
                where.append(where.length() == 0 ? " WHERE " : " AND ");
                where.append("fecha_de_captura <= ?");
                params.add(fechaFin);
            }
            if (horaInicio != null && !horaInicio.isEmpty()) {
                where.append(where.length() == 0 ? " WHERE " : " AND ");
                where.append("hora_de_captura >= ?");
                params.add(horaInicio);
            }
            if (horaFin != null && !horaFin.isEmpty()) {
                where.append(where.length() == 0 ? " WHERE " : " AND ");
                where.append("hora_de_captura <= ?");
                params.add(horaFin);
            }

            String sql = "SELECT x, y, z, fecha_de_captura, hora_de_captura " +
                    "FROM datos_sensor " +
                    where.toString() +
                    " ORDER BY fecha_de_captura, hora_de_captura, id";

            List<Map<String, Object>> result = new ArrayList<>();

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int i = 0; i < params.size(); i++) {
                    ps.setString(i + 1, params.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> row = new HashMap<>();
                        row.put("x", rs.getInt("x"));
                        row.put("y", rs.getInt("y"));
                        row.put("z", rs.getInt("z"));
                        row.put("fecha_de_captura", rs.getString("fecha_de_captura"));
                        row.put("hora_de_captura", rs.getString("hora_de_captura"));
                        result.add(row);
                    }
                }
            } catch (SQLException e) {
                log("[DB] Error consultando: " + e.getMessage());
            }

            log("[DB] Registros devueltos: " + result.size());
            return result;
        }
    }
}