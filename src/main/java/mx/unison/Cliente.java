package mx.unison;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.fazecast.jSerialComm.SerialPort;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.*;
import java.net.Socket;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.Base64;
import java.util.Scanner;
import java.awt.Color;
import javax.swing.border.LineBorder;



public class Cliente {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            MonitorApp app = new MonitorApp();
            app.setVisible(true);
        });
    }
}

// ---------- Cliente de socket ----------

class SocketClient {
    private static final int ENC_KEY = 123;
    private static final Gson gson = new Gson();

    private final String host;
    private final int port;

    private Socket socket;
    private BufferedReader in;
    private BufferedWriter out;

    public SocketClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public void connect() throws IOException {
        if (socket != null) return;
        socket = new Socket(host, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));
        System.out.println("[CLIENTE] Conectado a " + host + ":" + port);
    }

    public synchronized Map<String, Object> sendRequest(Map<String, Object> data) throws IOException {
        String json = gson.toJson(data);
        String encrypted = encryptText(json);
        out.write(encrypted);
        out.newLine();
        out.flush();

        String line = in.readLine();
        if (line == null) {
            throw new IOException("Conexión cerrada por el servidor");
        }
        String respJson = decryptText(line.trim());
        return gson.fromJson(respJson, new TypeToken<Map<String, Object>>(){}.getType());
    }

    public void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {}
    }

    private static byte[] xorEncrypt(byte[] data) {
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) (data[i] ^ ENC_KEY);
        }
        return out;
    }

    private static String encryptText(String text) {
        byte[] encrypted = xorEncrypt(text.getBytes());
        return Base64.getEncoder().encodeToString(encrypted);
    }

    private static String decryptText(String text) {
        byte[] raw = Base64.getDecoder().decode(text);
        byte[] decrypted = xorEncrypt(raw);
        return new String(decrypted);
    }
}

// ---------- Simulador de datos (modo SIMULADO) ----------

class DataSimulator extends Thread {
    public interface Listener {
        void onNewData(int x, int y, int z);
    }

    private final Listener listener;
    private volatile boolean running = true;

    public DataSimulator(Listener listener) {
        this.listener = listener;
        setDaemon(true);
    }

    public void detener() {
        running = false;
    }

    @Override
    public void run() {
        Random rnd = new Random();
        while (running) {
            int x = rnd.nextInt(101);
            int y = rnd.nextInt(101);
            int z = rnd.nextInt(101);
            listener.onNewData(x, y, z);
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ignored) {}
        }
    }
}

// ---------- Lector desde Arduino (puerto serie) ----------

class SerialReader extends Thread {

    public interface Listener {
        void onNewData(int x, int y, int z);
    }

    private final SerialPort port;
    private final Listener listener;
    private volatile boolean running = true;

    public SerialReader(SerialPort port, Listener listener) {
        this.port = port;
        this.listener = listener;
        setDaemon(true);
    }

    public void detener() {
        running = false;
        try {
            if (port.isOpen()) {
                port.closePort();
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void run() {
        if (!port.openPort()) {
            System.err.println("[SERIAL] No se pudo abrir el puerto " + port.getSystemPortName());
            return;
        }

        port.setBaudRate(9600);
        // Modo de lectura bloqueante: espera datos en vez de salirse
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 1000, 0);

        System.out.println("[SERIAL] Leyendo de " + port.getSystemPortName());

        try (Scanner scanner = new Scanner(port.getInputStream())) {
            while (running) {
                // Espera hasta tener una línea; si no hay, sigue intentando
                if (!scanner.hasNextLine()) {
                    continue;
                }

                String line = scanner.nextLine().trim();
                if (line.isEmpty()) continue;

                // Ejemplo de línea: "x:23,y:45,z:89"
                String[] parts = line.split(",");
                if (parts.length < 3) continue;

                try {
                    int x = parseValue(parts[0], "x");
                    int y = parseValue(parts[1], "y");
                    int z = parseValue(parts[2], "z");

                    listener.onNewData(x, y, z);

                } catch (NumberFormatException e) {
                    System.err.println("[SERIAL] Línea mal formada: " + line);
                }
            }
        } finally {
            if (port.isOpen()) {
                port.closePort();
            }
            System.out.println("[SERIAL] Lectura detenida");
        }
    }

    // Convierte "x:23" → 23, "y:100" → 100, etc.
    private int parseValue(String part, String expectedPrefix) throws NumberFormatException {
        part = part.trim();
        int idx = part.indexOf(':');
        if (idx == -1) {
            throw new NumberFormatException("No se encontró ':' en " + part);
        }
        String numStr = part.substring(idx + 1).trim();
        return Integer.parseInt(numStr);
    }
}

// ---------- Panel de gráfica (colores x,y,z) ----------

class LineChartPanel extends JPanel {
    private final int maxPoints = 50;
    private final java.util.List<Integer> dataX = new ArrayList<>();
    private final java.util.List<Integer> dataY = new ArrayList<>();
    private final java.util.List<Integer> dataZ = new ArrayList<>();

    public LineChartPanel() {
        setBackground(Color.WHITE);
    }

    public synchronized void addPoint(int x, int y, int z) {
        dataX.add(x);
        dataY.add(y);
        dataZ.add(z);
        if (dataX.size() > maxPoints) {
            dataX.remove(0);
            dataY.remove(0);
            dataZ.remove(0);
        }
        repaint();
    }

    public synchronized void setData(List<Integer> xs, List<Integer> ys, List<Integer> zs) {
        dataX.clear();
        dataY.clear();
        dataZ.clear();
        dataX.addAll(xs);
        dataY.addAll(ys);
        dataZ.addAll(zs);
        repaint();
    }

    @Override
    protected synchronized void paintComponent(Graphics g) {
        super.paintComponent(g);

        int width = getWidth();
        int height = getHeight();
        if (width < 10 || height < 10) return;

        int margin = 20;
        int x0 = margin;
        int y0 = height - margin;
        int x1 = width - margin;
        int y1 = margin;

        // Ejes en negro
        g.setColor(Color.BLACK);
        g.drawLine(x0, y0, x1, y0);  // eje X
        g.drawLine(x0, y0, x0, y1);  // eje Y

        // X en azul, Y en rojo, Z en verde
        drawSeries(g, dataX, x0, y0, x1, y1, Color.BLUE);   // x
        drawSeries(g, dataY, x0, y0, x1, y1, Color.RED);    // y
        drawSeries(g, dataZ, x0, y0, x1, y1, Color.GREEN);  // z
    }

    private void drawSeries(Graphics g, List<Integer> data,
                            int x0, int y0, int x1, int y1, Color color) {
        if (data.size() < 2) return;

        int max = Collections.max(data);
        int min = Collections.min(data);
        if (max == min) max++;  // evitar división por cero

        int plotWidth = x1 - x0;
        int plotHeight = y0 - y1;
        double stepX = (double) plotWidth / (data.size() - 1);

        g.setColor(color);

        int prevX = x0;
        int prevY = y0 - (int) (((data.get(0) - min) / (double) (max - min)) * plotHeight);

        for (int i = 1; i < data.size(); i++) {
            int x = x0 + (int) (i * stepX);
            int val = data.get(i);
            int y = y0 - (int) (((val - min) / (double) (max - min)) * plotHeight);
            g.drawLine(prevX, prevY, x, y);
            prevX = x;
            prevY = y;
        }
    }
}

// ---------- Aplicación principal Swing ----------

class MonitorApp extends JFrame {

    private final SocketClient client;

    private DataSimulator simulator;
    private SerialReader serialReader;
    private boolean leyendo = false;
    private String modoLectura = "SIMULADO";

    private final CardLayout cardLayout;
    private final JPanel cardPanel;

    final MonitorPanel monitorPanel;
    final HistoricoPanel historicoPanel;

    private ServerLogWindow logWindow;

    public MonitorApp() {
        setTitle("Sistema de Monitoreo");
        setSize(900, 600);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        client = new SocketClient("127.0.0.1", 5000);
        try {
            client.connect();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this,
                    "No se pudo conectar al servidor: " + e.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
            dispose();
            throw new RuntimeException(e);
        }

        cardLayout = new CardLayout();
        cardPanel = new JPanel(cardLayout);

        InicioPanel inicioPanel = new InicioPanel(this);
        monitorPanel = new MonitorPanel(this);
        historicoPanel = new HistoricoPanel(this);

        cardPanel.add(inicioPanel, "INICIO");
        cardPanel.add(monitorPanel, "MONITOR");
        cardPanel.add(historicoPanel, "HISTORICO");

        add(cardPanel);

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                monitorPanel.repaint();
                historicoPanel.repaint();
            }
        });
    }

    public void showView(String name) {
        cardLayout.show(cardPanel, name);
    }

    public void setModoLectura(String modo) {
        this.modoLectura = modo;
        System.out.println("[APP] Modo de lectura: " + modo);
    }

    public void startReading() {
        if (leyendo) return;
        leyendo = true;

        if ("SIMULADO".equals(modoLectura)) {
            // ----- MODO SIMULADO -----
            simulator = new DataSimulator((x, y, z) -> {
                enviarAlServidorYGraficar(x, y, z);
            });
            simulator.start();

        } else {
            SerialPort selected = null;
            for (SerialPort p : SerialPort.getCommPorts()) {
                if (p.getSystemPortName().equals(modoLectura)) {
                    selected = p;
                    break;
                }
            }

            if (selected == null) {
                JOptionPane.showMessageDialog(this,
                        "No se encontró el puerto " + modoLectura,
                        "Error", JOptionPane.ERROR_MESSAGE);
                leyendo = false;
                return;
            }

            serialReader = new SerialReader(selected, (x, y, z) -> {
                enviarAlServidorYGraficar(x, y, z);
            });
            serialReader.start();
        }
    }

    private void enviarAlServidorYGraficar(int x, int y, int z) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("x", x);
        payload.put("y", y);
        payload.put("z", z);

        LocalDateTime now = LocalDateTime.now();
        payload.put("fecha_de_captura", now.toLocalDate().toString());
        payload.put("hora_de_captura", now.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm:ss")));

        Map<String, Object> request = new HashMap<>();
        request.put("type", "insert");
        request.put("payload", payload);

        try {
            client.sendRequest(request);
        } catch (IOException ex) {
            System.err.println("[CLIENTE] Error al enviar: " + ex.getMessage());
        }

        SwingUtilities.invokeLater(() -> monitorPanel.addPoint(x, y, z));
    }

    public void stopReading() {
        if (!leyendo) return;
        leyendo = false;

        if (simulator != null) {
            simulator.detener();
            simulator = null;
        }
        if (serialReader != null) {
            serialReader.detener();
            serialReader = null;
        }
    }

    public void queryHistory(Map<String, Object> filtros, HistoricoPanel.ResultCallback callback) {
        new Thread(() -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            try {
                Map<String, Object> request = new HashMap<>();
                request.put("type", "query");
                request.put("payload", filtros);
                Map<String, Object> resp = client.sendRequest(request);
                if ("query_result".equals(resp.get("type"))) {
                    Object rowsObj = resp.get("rows");
                    if (rowsObj instanceof List) {
                        rows = (List<Map<String, Object>>) rowsObj;
                    }
                }
            } catch (Exception e) {
                System.err.println("[CLIENTE] Error al consultar histórico: " + e.getMessage());
            }

            List<Map<String, Object>> finalRows = rows;
            SwingUtilities.invokeLater(() -> callback.onResult(finalRows));
        }).start();
    }

    public void showServerLog() {
        if (logWindow == null) {
            logWindow = new ServerLogWindow();
        }
        logWindow.setVisible(true);
        logWindow.reload();
    }

    @Override
    public void dispose() {
        stopReading();
        client.close();
        super.dispose();
    }
}
// ---------- Panel Inicio ----------

class InicioPanel extends JPanel {
    public InicioPanel(MonitorApp app) {
        // Paleta de colores
        Color headerColor  = Color.decode("#00529e");
        Color buttonBg     = Color.decode("#f8bb00");
        Color buttonBorder = Color.decode("#d99e30");

        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(headerColor);

        // ---- Logo ----
        JLabel lblLogo = new JLabel();
        lblLogo.setAlignmentX(Component.CENTER_ALIGNMENT);
        try {
            // 1) Intentar cargar desde resources (src/main/resources/logo.png)
            java.net.URL url = getClass().getResource("/logo.png");
            ImageIcon rawIcon;

            if (url != null) {
                rawIcon = new ImageIcon(url);
            } else {
                // 2) Si no está en resources, intentar desde el directorio de ejecución (logo.png)
                rawIcon = new ImageIcon("logo.png");
            }

            Image img = rawIcon.getImage().getScaledInstance(300, 250, Image.SCALE_SMOOTH);
            lblLogo.setIcon(new ImageIcon(img));
        } catch (Exception e) {
            System.err.println("No se pudo cargar el logo: " + e.getMessage());
        }

        // ---- Textos ----
        JLabel lblUni = new JLabel("Universidad de Sonora", SwingConstants.CENTER);
        lblUni.setFont(new Font("Segoe UI", Font.BOLD, 28));
        lblUni.setForeground(Color.WHITE);  // ahora blanco por fondo azul
        lblUni.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel lblSys = new JLabel("Sistema de Monitoreo", SwingConstants.CENTER);
        lblSys.setFont(new Font("Segoe UI", Font.PLAIN, 20));
        lblSys.setForeground(Color.WHITE);
        lblSys.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel lblAutor = new JLabel("Autor: Dante Durand Morales", SwingConstants.CENTER);
        lblAutor.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        lblAutor.setForeground(Color.WHITE);
        lblAutor.setAlignmentX(Component.CENTER_ALIGNMENT);

        // ---- Botones (más grandes) ----
        JButton btnMonitor = new JButton("Monitor");
        styleButton(btnMonitor, buttonBg, buttonBorder);
        btnMonitor.setFont(new Font("Segoe UI", Font.BOLD, 16));
        btnMonitor.setAlignmentX(Component.CENTER_ALIGNMENT);
        btnMonitor.addActionListener(e -> app.showView("MONITOR"));

        JButton btnHist = new JButton("Histórico");
        styleButton(btnHist, buttonBg, buttonBorder);
        btnHist.setFont(new Font("Segoe UI", Font.BOLD, 16));
        btnHist.setAlignmentX(Component.CENTER_ALIGNMENT);
        btnHist.addActionListener(e -> app.showView("HISTORICO"));

        JButton btnServidor = new JButton("Servidor");
        styleButton(btnServidor, buttonBg, buttonBorder);
        btnServidor.setFont(new Font("Segoe UI", Font.BOLD, 16));
        btnServidor.setAlignmentX(Component.CENTER_ALIGNMENT);
        btnServidor.addActionListener(e -> app.showServerLog());

        // ---- Layout vertical ----
        add(Box.createVerticalStrut(40));   // espacio arriba
        add(lblLogo);
        add(Box.createVerticalStrut(15));
        add(lblUni);
        add(Box.createVerticalStrut(10));
        add(lblSys);
        add(Box.createVerticalStrut(5));
        add(lblAutor);
        add(Box.createVerticalStrut(40));
        add(btnMonitor);
        add(Box.createVerticalStrut(15));
        add(btnHist);
        add(Box.createVerticalStrut(10));
        add(btnServidor);
        add(Box.createVerticalGlue());
    }

    private void styleButton(JButton btn, Color bg, Color borderColor) {
        btn.setBackground(bg);
        btn.setForeground(Color.BLACK);
        btn.setFocusPainted(false);
        btn.setBorder(new LineBorder(borderColor, 2, true));
        btn.setOpaque(true);
        btn.setContentAreaFilled(true);
        btn.setMargin(new Insets(8, 25, 8, 25));
    }
}

// ---------- Panel Monitor ----------

class MonitorPanel extends JPanel {
    private final MonitorApp app;
    private final JButton btnStartStop;
    private final LineChartPanel chart;
    private final JComboBox<String> comboPuertos;

    public MonitorPanel(MonitorApp app) {
        this.app = app;
        setLayout(new BorderLayout());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));

        Color headerColor  = Color.decode("#00529e");
        Color buttonBg     = Color.decode("#f8bb00");
        Color buttonBorder = Color.decode("#d99e30");

        top.setBackground(headerColor);

        JLabel lblPuerto = new JLabel("Puerto:");
        lblPuerto.setForeground(Color.WHITE);
        top.add(lblPuerto);

        String arduinoPort = findArduinoPort();

        java.util.List<String> opciones = new ArrayList<>();
        opciones.add("SIMULADO");
        if (arduinoPort != null) {
            opciones.add(arduinoPort);
        }


        comboPuertos = new JComboBox<>(opciones.toArray(new String[0]));
        top.add(comboPuertos);

        btnStartStop = new JButton("Iniciar lectura");
        styleButton(btnStartStop, buttonBg, buttonBorder);
        top.add(btnStartStop);

        JButton btnInicio = new JButton("Inicio");
        styleButton(btnInicio, buttonBg, buttonBorder);
        top.add(btnInicio);

        add(top, BorderLayout.NORTH);

        chart = new LineChartPanel();
        add(chart, BorderLayout.CENTER);


        comboPuertos.addActionListener(e -> {
            String seleccionado = (String) comboPuertos.getSelectedItem();

            app.stopReading();

            btnStartStop.setText("Iniciar lectura");

            chart.setData(
                    new ArrayList<>(),
                    new ArrayList<>(),
                    new ArrayList<>()
            );

            app.setModoLectura(seleccionado);
        });

        btnStartStop.addActionListener(e -> toggle());


        btnInicio.addActionListener(e -> app.showView("INICIO"));

        if (arduinoPort != null) {
            comboPuertos.setSelectedItem(arduinoPort);
            app.setModoLectura(arduinoPort);
        } else {
            comboPuertos.setSelectedItem("SIMULADO");
            app.setModoLectura("SIMULADO");
        }
    }

    private void toggle() {
        if (btnStartStop.getText().startsWith("Iniciar")) {
            app.startReading();
            btnStartStop.setText("Detener lectura");
        } else {
            app.stopReading();
            btnStartStop.setText("Iniciar lectura");
        }
    }

    public void addPoint(int x, int y, int z) {
        chart.addPoint(x, y, z);
    }

    private static String findArduinoPort() {
        SerialPort[] ports = SerialPort.getCommPorts();
        String fallback = null;

        for (SerialPort p : ports) {
            String name = p.getSystemPortName();
            String desc = (p.getDescriptivePortName() + " " +
                    p.getPortDescription()).toLowerCase();

            if (fallback == null) {
                fallback = name;
            }

            if (desc.contains("arduino")
                    || desc.contains("usb-serial")
                    || desc.contains("usb serial")
                    || desc.contains("ch340")
                    || desc.contains("silabs")
                    || desc.contains("cp210")
            ) {
                System.out.println("[MONITOR] Detectado Arduino en " + name + " (" + desc + ")");
                return name;
            }
        }
        return null;
    }

    private void styleButton(JButton btn, Color bg, Color borderColor) {
        btn.setBackground(bg);
        btn.setForeground(Color.BLACK);
        btn.setFocusPainted(false);
        btn.setBorder(new LineBorder(borderColor, 2, true));
        btn.setOpaque(true);
        btn.setContentAreaFilled(true);
    }

}

// ---------- Panel Histórico ----------

class HistoricoPanel extends JPanel {

    public interface ResultCallback {
        void onResult(List<Map<String, Object>> rows);
    }

    private final MonitorApp app;
    private final JTextField txtFechaIni;
    private final JTextField txtFechaFin;
    private final JTextField txtHoraIni;
    private final JTextField txtHoraFin;
    private final JLabel lblEstado;
    private final LineChartPanel chart;

    public HistoricoPanel(MonitorApp app) {
        this.app = app;
        setLayout(new BorderLayout());

        Color headerColor  = Color.decode("#00529e");
        Color buttonBg     = Color.decode("#f8bb00");
        Color buttonBorder = Color.decode("#d99e30");

        JPanel barraSuperior = new JPanel(new FlowLayout(FlowLayout.LEFT));
        barraSuperior.setBackground(headerColor);

        JButton btnInicio = new JButton("Inicio");
        styleButton(btnInicio, buttonBg, buttonBorder);
        barraSuperior.add(btnInicio);

        // ====== PANEL DE FILTROS ======
        JPanel filtros = new JPanel(new GridBagLayout());
        filtros.setBackground(headerColor);

        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.fill = GridBagConstraints.HORIZONTAL;

        txtFechaIni = new JTextField(10);
        txtFechaFin = new JTextField(10);
        txtHoraIni = new JTextField(10);
        txtHoraFin = new JTextField(10);

        JLabel lblFechaIni = new JLabel("Fecha inicio (YYYY-MM-DD):");
        JLabel lblFechaFin = new JLabel("Fecha fin (YYYY-MM-DD):");
        JLabel lblHoraIni  = new JLabel("Hora inicio (HH:MM:SS):");
        JLabel lblHoraFin  = new JLabel("Hora fin (HH:MM:SS):");

        lblFechaIni.setForeground(Color.WHITE);
        lblFechaFin.setForeground(Color.WHITE);
        lblHoraIni.setForeground(Color.WHITE);
        lblHoraFin.setForeground(Color.WHITE);

        c.gridx = 0; c.gridy = 0;
        filtros.add(lblFechaIni, c);
        c.gridx = 1;
        filtros.add(txtFechaIni, c);

        c.gridx = 0; c.gridy = 1;
        filtros.add(lblFechaFin, c);
        c.gridx = 1;
        filtros.add(txtFechaFin, c);

        c.gridx = 2; c.gridy = 0;
        filtros.add(lblHoraIni, c);
        c.gridx = 3;
        filtros.add(txtHoraIni, c);

        c.gridx = 2; c.gridy = 1;
        filtros.add(lblHoraFin, c);
        c.gridx = 3;
        filtros.add(txtHoraFin, c);

        JButton btnCargar = new JButton("Cargar datos");
        styleButton(btnCargar, buttonBg, buttonBorder);
        c.gridx = 4; c.gridy = 0; c.gridheight = 2;
        filtros.add(btnCargar, c);

        JPanel topContainer = new JPanel(new BorderLayout());
        topContainer.add(barraSuperior, BorderLayout.NORTH);
        topContainer.add(filtros, BorderLayout.CENTER);

        add(topContainer, BorderLayout.NORTH);

        lblEstado = new JLabel(" ");
        add(lblEstado, BorderLayout.SOUTH);

        chart = new LineChartPanel();
        add(chart, BorderLayout.CENTER);

        // ====== LISTENERS ======
        btnInicio.addActionListener(e -> app.showView("INICIO"));

        btnCargar.addActionListener(e -> cargar());
    }

    private void cargar() {
        lblEstado.setText("Cargando datos...");
        Map<String, Object> filtros = new HashMap<>();
        filtros.put("fecha_inicio", vacioANull(txtFechaIni.getText()));
        filtros.put("fecha_fin", vacioANull(txtFechaFin.getText()));
        filtros.put("hora_inicio", vacioANull(txtHoraIni.getText()));
        filtros.put("hora_fin", vacioANull(txtHoraFin.getText()));

        app.queryHistory(filtros, rows -> {
            lblEstado.setText("Datos cargados: " + rows.size() + " registro(s)");
            if (rows.isEmpty()) {
                chart.setData(Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
                return;
            }
            List<Integer> xs = new ArrayList<>();
            List<Integer> ys = new ArrayList<>();
            List<Integer> zs = new ArrayList<>();

            for (Map<String, Object> row : rows) {
                xs.add(((Number) row.get("x")).intValue());
                ys.add(((Number) row.get("y")).intValue());
                zs.add(((Number) row.get("z")).intValue());
            }
            chart.setData(xs, ys, zs);
        });
    }

    private String vacioANull(String s) {
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    private void styleButton(JButton btn, Color bg, Color borderColor) {
        btn.setBackground(bg);
        btn.setForeground(Color.BLACK);
        btn.setFocusPainted(false);
        btn.setBorder(new LineBorder(borderColor, 2, true));
        btn.setOpaque(true);
        btn.setContentAreaFilled(true);
    }

    class ServerLogWindow extends JFrame {

        private final JTextArea textArea;
        private static final String LOG_FILE = "servidor.log";

        public ServerLogWindow() {
            setTitle("Log del Servidor");
            setSize(700, 500);
            setLocationRelativeTo(null);

            textArea = new JTextArea();
            textArea.setEditable(false);
            textArea.setFont(new Font("Consolas", Font.PLAIN, 12));

            JScrollPane scroll = new JScrollPane(textArea);
            add(scroll, BorderLayout.CENTER);

            JButton btnActualizar = new JButton("Actualizar");
            btnActualizar.addActionListener(e -> reload());

            JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            bottom.add(btnActualizar);
            add(bottom, BorderLayout.SOUTH);

            reload();
        }

        public void reload() {
            try {
                java.nio.file.Path path = java.nio.file.Paths.get(LOG_FILE);
                if (!java.nio.file.Files.exists(path)) {
                    textArea.setText(
                            "Aún no se ha generado el archivo de log (" + LOG_FILE + ").\n" +
                                    "Asegúrate de que el servidor esté en ejecución."
                    );
                    return;
                }
                String content = java.nio.file.Files.readString(path);
                textArea.setText(content);
                // ir al final
                textArea.setCaretPosition(textArea.getDocument().getLength());
            } catch (IOException ex) {
                textArea.setText("Error al leer el log: " + ex.getMessage());
            }
        }
    }

}

class ServerLogWindow extends JFrame {

    private final JTextArea textArea;
    private static final String LOG_FILE = "servidor.log";
    private final javax.swing.Timer timer;

    public ServerLogWindow() {
        setTitle("Log del Servidor");
        setSize(700, 500);
        setLocationRelativeTo(null);

        textArea = new JTextArea();
        textArea.setEditable(false);
        textArea.setFont(new Font("Consolas", Font.PLAIN, 12));

        JScrollPane scroll = new JScrollPane(textArea);
        add(scroll, BorderLayout.CENTER);

        timer = new javax.swing.Timer(1000, e -> {
            if (isVisible()) {
                reload();
            }
        });
        timer.start();

        reload();

        setDefaultCloseOperation(HIDE_ON_CLOSE);
    }

    public void reload() {
        try {
            java.nio.file.Path path = java.nio.file.Paths.get(LOG_FILE);
            if (!java.nio.file.Files.exists(path)) {
                textArea.setText(
                        "Aún no se ha generado el archivo de log (" + LOG_FILE + ").\n" +
                                "Asegúrate de que el servidor esté en ejecución."
                );
                return;
            }
            String content = java.nio.file.Files.readString(path);
            textArea.setText(content);

            textArea.setCaretPosition(textArea.getDocument().getLength());
        } catch (IOException ex) {
            textArea.setText("Error al leer el log: " + ex.getMessage());
        }
    }
}