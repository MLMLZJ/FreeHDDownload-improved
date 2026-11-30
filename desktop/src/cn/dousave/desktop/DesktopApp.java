package cn.dousave.desktop;

import cn.dousave.app.VideoInfo;
import cn.dousave.app.VideoResolver;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DesktopApp extends JFrame {
    private static final Color GREEN = new Color(8, 127, 114);
    private final JTextArea input = new JTextArea(4, 40);
    private final JTextArea body = new JTextArea(6, 40);
    private final JLabel status = new JLabel("等待分享链接或抖音文章口令");
    private final JLabel title = new JLabel();
    private final JLabel metadata = new JLabel();
    private final JTextField directory = new JTextField();
    private final DefaultComboBoxModel<VideoInfo.Variant> variants = new DefaultComboBoxModel<>();
    private final JComboBox<VideoInfo.Variant> quality = new JComboBox<>(variants);
    private final JLabel imageLabel = new JLabel("选择图片（不选则全部保存）");
    private final DefaultListModel<Integer> galleryModel = new DefaultListModel<>();
    private final JList<Integer> galleryList = new JList<>(galleryModel);
    private final JScrollPane galleryScroll = new JScrollPane(galleryList);
    private final cn.dousave.app.ThumbnailLoader thumbnails = new cn.dousave.app.ThumbnailLoader();
    /** Gallery indexes whose preview is queued or loading, so a row is fetched at most once. */
    private final java.util.Set<Integer> thumbnailPending =
        java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private final JButton analyze = button("解析", true);
    private final JButton videoButton = button("保存视频", true);
    private final JButton imageButton = button("保存图片", true);
    private final JButton cancelButton = button("取消", false);
    private final JButton biliAccount = button("B站登录", false);
    private BiliLoginDialog loginDialog;
    private final JPanel result = new JPanel();
    private final JProgressBar progress = new JProgressBar();
    private final DefaultListModel<String> historyModel = new DefaultListModel<>();
    private final JList<String> historyList = new JList<>(historyModel);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final java.util.Properties settings = new java.util.Properties();
    private final Path dataDirectory;
    private final Timer debounce;
    private final HistoryStore history;
    private Future<?> task;
    private VideoInfo info;
    private int generation;
    private boolean busy;
    private boolean downloading;
    /** Guards the combo box against the selection event raised while its model is being filled. */
    private boolean fillingQuality;
    private final java.util.concurrent.atomic.AtomicLong partLoads = new java.util.concurrent.atomic.AtomicLong();

    public static void main(String[] arguments) throws Exception {
        configureLook();
        SwingUtilities.invokeLater(() -> {
            DesktopApp app = new DesktopApp();
            app.setVisible(true);
            if (arguments.length > 0) {
                app.input.setText(String.join(" ", arguments));
            }
        });
    }

    public static void configureLook() {
        System.setProperty("flatlaf.useNativeLibrary", "false");
        com.formdev.flatlaf.FlatLightLaf.setup();
        UIManager.put("Button.arc", 6);
        UIManager.put("Component.arc", 6);
        Font font = new Font("Microsoft YaHei UI", Font.PLAIN, 14);
        for (Object key : UIManager.getDefaults().keySet()) {
            if (UIManager.get(key) instanceof javax.swing.plaf.FontUIResource) {
                UIManager.put(key, new javax.swing.plaf.FontUIResource(font));
            }
        }
    }

    public DesktopApp() {
        super("无水印下载 · Free HD Download");
        String appData = System.getenv("LOCALAPPDATA");
        if (appData == null || appData.isEmpty()) {
            appData = System.getProperty("user.home");
        }
        Path storage = Paths.get(appData, "FreeHDDownload");
        String override = System.getProperty("freehd.dataDirectory", "");
        if (!override.isEmpty()) {
            storage = Paths.get(override);
        }
        try {
            Files.createDirectories(storage);
            Path check = Files.createTempFile(storage, ".write-test-", ".tmp");
            Files.delete(check);
        } catch (Exception error) {
            storage = Paths.get(System.getProperty("user.dir"), "FreeHDDownload-data");
        }
        dataDirectory = storage;
        history = new HistoryStore(dataDirectory);
        DesktopDownload.logFile = dataDirectory.resolve("downloads.jsonl");
        try {
            Files.createDirectories(dataDirectory.resolve("temp"));
            System.setProperty("java.io.tmpdir", dataDirectory.resolve("temp").toString());
            Path settingsFile = dataDirectory.resolve("settings.properties");
            if (Files.exists(settingsFile)) {
                try (java.io.InputStream stream = Files.newInputStream(settingsFile)) {
                    settings.load(stream);
                }
            }
        } catch (Exception error) {
            status.setText("无法读取设置，将使用默认目录");
        }
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(780, 680));
        setSize(940, 860);
        setLocationRelativeTo(null);
        debounce = new Timer(900, event -> resolve());
        debounce.setRepeats(false);
        buildUi();
        readHistory();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (downloading) {
                    int answer = JOptionPane.showConfirmDialog(DesktopApp.this, "下载尚未结束，取消下载并退出？", "退出", JOptionPane.YES_NO_OPTION);
                    if (answer != JOptionPane.YES_OPTION) {
                        return;
                    }
                }
                debounce.stop();
                if (loginDialog != null) {
                    loginDialog.dispose();
                }
                worker.shutdownNow();
                dispose();
            }
        });
    }

    private void buildUi() {
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        content.setBackground(new Color(246, 248, 250));
        JPanel heading = new JPanel(new BorderLayout(12, 0));
        heading.setOpaque(false);
        JLabel brand = new JLabel("无水印下载");
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 27));
        brand.setForeground(GREEN);
        heading.add(brand, BorderLayout.WEST);
        heading.add(new JLabel("WINDOWS  /  1.2.4", JLabel.RIGHT), BorderLayout.EAST);
        content.add(heading);
        content.add(Box.createVerticalStrut(22));
        content.add(new JLabel("分享链接 / 文章口令"));
        content.add(Box.createVerticalStrut(8));
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.setMargin(new Insets(12, 12, 12, 12));
        input.setName("shareInput");
        input.setToolTipText("粘贴抖音、小红书、B站完整分享内容");
        content.add(new JScrollPane(input));
        JPanel actions = flow();
        JButton paste = button("粘贴", false);
        paste.addActionListener(event -> {
            try {
                Object value = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
                input.setText(value.toString());
            } catch (Exception error) {
                message("剪贴板没有可用的文字");
            }
        });
        JButton clear = button("清空", false);
        clear.addActionListener(event -> {
            if (downloading) {
                return;
            }
            input.setText("");
            status.setText("等待分享链接或抖音文章口令");
        });
        analyze.addActionListener(event -> resolve());
        actions.add(paste);
        actions.add(clear);
        actions.add(analyze);
        biliAccount.addActionListener(event -> manageBiliAccount());
        updateBiliAccount();
        actions.add(biliAccount);
        content.add(actions);
        directory.setEditable(false);
        directory.setText(settings.getProperty("directory", Paths.get(System.getProperty("user.home"), "Downloads", "无水印下载").toString()));
        JPanel location = new JPanel(new BorderLayout(10, 0));
        location.setOpaque(false);
        location.add(new JLabel("保存到"), BorderLayout.WEST);
        location.add(directory, BorderLayout.CENTER);
        JButton choose = button("选择目录", false);
        choose.addActionListener(event -> {
            JFileChooser chooser = new JFileChooser(directory.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                directory.setText(chooser.getSelectedFile().getAbsolutePath());
                settings.setProperty("directory", directory.getText());
                try (java.io.OutputStream stream = Files.newOutputStream(dataDirectory.resolve("settings.properties"))) {
                    settings.store(stream, "Free HD Download");
                } catch (Exception error) {
                    message("无法保存目录设置：" + error.getMessage());
                }
            }
        });
        location.add(choose, BorderLayout.EAST);
        content.add(location);
        content.add(Box.createVerticalStrut(12));
        status.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));
        content.add(status);
        result.setLayout(new BoxLayout(result, BoxLayout.Y_AXIS));
        result.setOpaque(false);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18));
        title.setAlignmentX(0);
        title.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
        metadata.setAlignmentX(0);
        result.add(title);
        result.add(metadata);
        result.add(Box.createVerticalStrut(10));
        body.setEditable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setMargin(new Insets(10, 10, 10, 10));
        result.add(new JScrollPane(body));
        result.add(Box.createVerticalStrut(10));
        quality.setPreferredSize(new Dimension(Integer.MAX_VALUE, quality.getPreferredSize().height));
        quality.setMaximumSize(new Dimension(Integer.MAX_VALUE, quality.getPreferredSize().height));
        quality.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                Component row = super.getListCellRendererComponent(list, value, index, selected, focused);
                setText(value instanceof VideoInfo.Variant ? ((VideoInfo.Variant) value).label() : String.valueOf(value));
                return row;
            }
        });
        quality.addActionListener(event -> {
            // Filling the model selects index 0, which fires an event; those programmatic
            // selections must not trigger a fetch, or every multi-part link would load P1.
            if (fillingQuality || downloading) {
                return;
            }
            Object value = quality.getSelectedItem();
            if (!(value instanceof VideoInfo.Variant) || info == null) {
                return;
            }
            loadVariantIfNeeded((VideoInfo.Variant) value);
        });
        galleryList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        galleryList.setVisibleRowCount(6);
        galleryList.setFixedCellHeight(64);
        galleryList.setToolTipText("Ctrl 点选或 Shift 连选；不选则保存全部。悬停或选中时加载缩略图");
        galleryList.setCellRenderer(new GalleryRowRenderer());
        // Load a preview only for rows the user points at, never for the whole gallery at once.
        galleryList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                loadVisibleThumbnails();
            }
        });
        galleryList.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(java.awt.event.MouseEvent event) {
                int index = galleryList.locationToIndex(event.getPoint());
                if (index >= 0) {
                    loadThumbnail(index);
                }
            }
        });
        imageLabel.setAlignmentX(0);
        galleryScroll.setAlignmentX(0);
        galleryScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 170));
        galleryScroll.setVisible(false);
        imageLabel.setVisible(false);
        result.add(imageLabel);
        result.add(galleryScroll);
        JPanel saveActions = flow();
        videoButton.addActionListener(event -> download(false));
        imageButton.addActionListener(event -> download(true));
        JButton copy = button("复制文案", false);
        copy.addActionListener(event -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(exportText()), null);
            status.setText("文案已复制");
        });
        JButton text = button("保存 TXT", false);
        text.addActionListener(event -> saveText());
        saveActions.add(videoButton);
        saveActions.add(imageButton);
        saveActions.add(copy);
        saveActions.add(text);
        result.add(saveActions);
        for (Component component : result.getComponents()) {
            if (component instanceof javax.swing.JComponent) {
                ((javax.swing.JComponent) component).setAlignmentX(0);
            }
        }
        result.setVisible(false);
        content.add(result);
        JPanel transfer = new JPanel(new BorderLayout(10, 0));
        transfer.setOpaque(false);
        progress.setVisible(false);
        cancelButton.setVisible(false);
        cancelButton.addActionListener(event -> {
            if (task != null && downloading) {
                task.cancel(true);
                status.setText("正在取消，请等待临时文件清理");
                cancelButton.setEnabled(false);
                worker.submit(() -> SwingUtilities.invokeLater(() -> {
                    if (downloading) {
                        finishDownload("已取消");
                    }
                }));
            }
        });
        transfer.add(progress, BorderLayout.CENTER);
        transfer.add(cancelButton, BorderLayout.EAST);
        content.add(transfer);
        content.add(Box.createVerticalStrut(16));
        JPanel recent = new JPanel(new BorderLayout());
        recent.setOpaque(false);
        recent.add(new JLabel("最近下载"), BorderLayout.WEST);
        JButton clearHistory = button("清空记录", false);
        clearHistory.addActionListener(event -> {
            try {
                history.clear();
            } catch (Exception error) {
                message("无法保存下载记录：" + error.getMessage());
            }
            renderHistory();
            if (!busy) {
                status.setText("记录已清空，本地文件保留");
            }
        });
        recent.add(clearHistory, BorderLayout.EAST);
        content.add(recent);
        historyList.setVisibleRowCount(3);
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        content.add(new JScrollPane(historyList));
        JPanel files = flow();
        JButton open = button("打开文件", false);
        open.addActionListener(event -> openHistory());
        JButton folder = button("打开下载目录", false);
        folder.addActionListener(event -> {
            String destination = directory.getText();
            try {
                openDownloadFolder(Paths.get(destination));
            } catch (Exception error) {
                JTextField directoryPath = new JTextField(destination, 35);
                directoryPath.setEditable(false);
                Object[] dialogContent = new Object[] {"无法打开下载目录。可复制下方路径到资源管理器。", directoryPath};
                JOptionPane.showMessageDialog(this, dialogContent, "无水印下载", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        files.add(open);
        files.add(folder);
        content.add(files);
        JLabel footer = new JLabel("抖音 · 小红书 · B站     /     Free HD Download · 开源桌面版");
        footer.setForeground(new Color(105, 115, 124));
        content.add(footer);
        for (java.awt.Component component : content.getComponents()) {
            if (component instanceof javax.swing.JComponent) {
                ((javax.swing.JComponent) component).setAlignmentX(0);
                Dimension preferred = component.getPreferredSize();
                component.setMaximumSize(new Dimension(Integer.MAX_VALUE, preferred.height));
            }
        }
        result.setMaximumSize(new Dimension(Integer.MAX_VALUE, 560));
        content.add(Box.createVerticalGlue());
        JScrollPane page = new JScrollPane(content);
        page.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        page.getVerticalScrollBar().setUnitIncrement(18);
        setContentPane(page);
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { changed(); }
            public void removeUpdate(DocumentEvent event) { changed(); }
            public void changedUpdate(DocumentEvent event) { changed(); }
        });
    }

    static void openDownloadFolder(Path directory) throws IOException {
        Path path = directory.toAbsolutePath().normalize();
        Files.createDirectories(path);
        String windowsDirectory = System.getenv("SystemRoot");
        if (windowsDirectory == null || windowsDirectory.isBlank()) {
            throw new IOException("找不到 Windows 资源管理器");
        }
        Path explorer = Paths.get(windowsDirectory, "explorer.exe");
        String folder = path.toString();
        if (path.equals(path.getRoot())) {
            folder += ".";
        }
        // Explorer treats an unquoted comma as an argument separator.
        new ProcessBuilder(explorer.toString(), "\"" + folder + "\"").start();
    }

    private void changed() {
        if (downloading) {
            return;
        }
        generation += 1;
        if (task != null) {
            task.cancel(true);
        }
        info = null;
        thumbnailPending.clear();
        galleryModel.clear();
        galleryScroll.setVisible(false);
        imageLabel.setVisible(false);
        result.setVisible(false);
        status.setText("等待分享链接或抖音文章口令");
        busy = false;
        analyze.setEnabled(true);
        debounce.stop();
        if (!input.getText().trim().isEmpty()) {
            debounce.restart();
        }
        revalidate();
    }

    private void resolve() {
        if (downloading || input.getText().trim().isEmpty()) {
            return;
        }
        debounce.stop();
        generation += 1;
        int token = generation;
        if (task != null) {
            task.cancel(true);
        }
        String share = input.getText();
        String cookie = settings.getProperty("biliCookie", "");
        busy = true;
        info = null;
        result.setVisible(false);
        analyze.setEnabled(false);
        status.setText("正在解析作品…");
        task = worker.submit(() -> {
            try {
                VideoInfo parsed = new VideoResolver(cookie).resolve(share);
                SwingUtilities.invokeLater(() -> {
                    if (generation != token) {
                        return;
                    }
                    info = parsed;
                    title.setText("<html>" + html(parsed.title) + "</html>");
                    String type = "视频";
                    if (parsed.variants.isEmpty()) {
                        type = "图文";
                    }
                    if (parsed.article) {
                        type = "文章";
                    }
                    metadata.setText(parsed.platform + " · " + parsed.author + " · " + type);
                    body.setText(parsed.description);
                    body.setCaretPosition(0);
                    fillingQuality = true;
                    try {
                        variants.removeAllElements();
                        for (VideoInfo.Variant variant : parsed.variants) {
                            variants.addElement(variant);
                        }
                    } finally {
                        fillingQuality = false;
                    }
                    quality.setVisible(!parsed.variants.isEmpty());
                    videoButton.setVisible(!parsed.variants.isEmpty());
                    if (!parsed.variants.isEmpty() && parsed.variants.get(0).needsLoad()) {
                        status.setText("共 " + parsed.variants.size() + " 个分P；选择后自动解析画质");
                    }
                    imageButton.setVisible(!parsed.images.isEmpty());
                    imageButton.setText("保存图片（" + parsed.images.size() + "）");
                    if (parsed.hasMotion()) {
                        imageButton.setText("保存静态照片和动态视频（" + parsed.images.size() + " 项）");
                    }
                    thumbnailPending.clear();
                    galleryModel.clear();
                    for (int index = 0; index < parsed.images.size(); index++) {
                        galleryModel.addElement(index);
                    }
                    galleryList.clearSelection();
                    galleryScroll.setVisible(!parsed.images.isEmpty());
                    imageLabel.setVisible(!parsed.images.isEmpty());
                    if (!parsed.images.isEmpty()) {
                        imageLabel.setText("选择图片（不选则保存全部）· 指向某项可预览");
                        // After layout, warm only the rows that are actually visible.
                        SwingUtilities.invokeLater(DesktopApp.this::loadVisibleThumbnails);
                    }
                    result.setVisible(true);
                    busy = false;
                    analyze.setEnabled(true);
                    status.setText("已获取作品");
                    if (!parsed.qualityMessage.isEmpty()) {
                        status.setText(parsed.qualityMessage);
                    }
                    if (!parsed.galleryNotice().isEmpty()) {
                        status.setText(parsed.galleryNotice());
                    }
                    revalidate();
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == token) {
                        busy = false;
                        analyze.setEnabled(true);
                        status.setText("解析失败：" + error.getMessage());
                    }
                });
            }
        });
        Timer timeout = new Timer(60000, event -> {
            if (generation == token && busy && !downloading) {
                generation += 1;
                task.cancel(true);
                busy = false;
                analyze.setEnabled(true);
                status.setText("解析超时，请检查网络后重试");
            }
        });
        timeout.setRepeats(false);
        timeout.start();
    }

    /** Selected rows, or every entry when nothing is selected, matching the "不选则全部" label. */
    static List<Integer> selection(int[] selectedIndices, int size) {
        return cn.dousave.app.DownloadPlan.selection(selectedIndices, size);
    }

    /** Stable cache key for the entry's whole mirror list (matches ThumbnailLoader.key). */
    private String thumbnailKey(int item) {
        if (info == null || item < 0 || item >= info.images.size()) {
            return "";
        }
        return cn.dousave.app.ThumbnailLoader.key(info.images.get(item).urls);
    }

    /** Queues the preview for one row unless it is already cached or in flight. */
    private void loadThumbnail(int item) {
        String key = thumbnailKey(item);
        if (key.isEmpty() || thumbnails.cached(key) != null) {
            return;
        }
        if (!thumbnailPending.add(item)) {
            return;
        }
        VideoInfo snapshot = info;
        java.util.List<String> urls = new java.util.ArrayList<>(snapshot.images.get(item).urls);
        worker.submit(() -> {
            byte[] bytes = thumbnails.load(urls);
            thumbnailPending.remove(item);
            SwingUtilities.invokeLater(() -> {
                if (bytes != null && info == snapshot) {
                    galleryList.repaint();
                }
            });
        });
    }

    /** Loads previews only for rows currently on screen (plus the selected ones). */
    private void loadVisibleThumbnails() {
        if (info == null || galleryModel.isEmpty()) {
            return;
        }
        for (int visible : galleryList.getSelectedIndices()) {
            loadThumbnail(visible);
        }
        java.awt.Rectangle view = galleryList.getVisibleRect();
        int first = galleryList.locationToIndex(new java.awt.Point(view.x, view.y));
        if (first < 0) {
            first = 0;
        }
        for (int row = first; row < galleryModel.size(); row++) {
            java.awt.Rectangle bounds = galleryList.getCellBounds(row, row);
            if (bounds == null || bounds.y > view.y + view.height) {
                break;
            }
            loadThumbnail(row);
        }
    }

    /** Row renderer: a preview thumbnail plus the entry label. Previews load lazily. */
    private final class GalleryRowRenderer extends JPanel implements javax.swing.ListCellRenderer<Integer> {
        private final JLabel preview = new JLabel();
        private final JLabel text = new JLabel();
        private final javax.swing.border.Border selectedBorder =
            BorderFactory.createLineBorder(GREEN, 2);
        private final javax.swing.border.Border normalBorder =
            BorderFactory.createEmptyBorder(2, 2, 2, 2);

        GalleryRowRenderer() {
            super(new BorderLayout(10, 0));
            setOpaque(true);
            preview.setPreferredSize(new Dimension(56, 56));
            preview.setHorizontalAlignment(JLabel.CENTER);
            preview.setBorder(normalBorder);
            PreviewIcon empty = new PreviewIcon(null, false);
            preview.setIcon(empty);
            add(preview, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Integer> list, Integer value,
                                                      int index, boolean selected, boolean focused) {
            int item = value == null ? -1 : value;
            String label = "#" + (item + 1);
            boolean motion = false;
            if (info != null && item >= 0 && item < info.images.size()) {
                VideoInfo.GalleryEntry entry = info.images.get(item);
                label = entry.label();
                motion = entry.motion;
            }
            text.setText(label);
            text.setEnabled(list.isEnabled());
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            text.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            preview.setBorder(selected ? selectedBorder : normalBorder);
            preview.setIcon(new PreviewIcon(thumbnails.cached(thumbnailKey(item)), motion));
            return this;
        }
    }

    /** Draws a cached preview, or a placeholder box (with a play mark for Live Photos). */
    private static final class PreviewIcon implements javax.swing.Icon {
        private final byte[] bytes;
        private final boolean motion;
        private java.awt.image.BufferedImage image;

        PreviewIcon(byte[] bytes, boolean motion) {
            this.bytes = bytes;
            this.motion = motion;
            if (bytes != null) {
                try {
                    java.awt.image.BufferedImage decoded =
                        javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                    if (decoded != null) {
                        java.awt.Image scaled = decoded.getScaledInstance(52, 52, java.awt.Image.SCALE_SMOOTH);
                        image = new java.awt.image.BufferedImage(52, 52, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                        java.awt.Graphics2D graphics = image.createGraphics();
                        graphics.drawImage(scaled, 0, 0, null);
                        graphics.dispose();
                    }
                } catch (Exception ignored) {
                    image = null;
                }
            }
        }

        @Override
        public int getIconWidth() {
            return 52;
        }

        @Override
        public int getIconHeight() {
            return 52;
        }

        @Override
        public void paintIcon(Component component, java.awt.Graphics graphics, int x, int y) {
            if (image != null) {
                graphics.drawImage(image, x, y, null);
            } else {
                graphics.setColor(new Color(228, 232, 236));
                graphics.fillRoundRect(x, y, 52, 52, 6, 6);
                graphics.setColor(new Color(160, 170, 180));
                graphics.drawString("…", x + 20, y + 31);
            }
            if (motion) {
                graphics.setColor(new Color(8, 127, 114, 220));
                int[] xs = {x + 18, x + 38, x + 18};
                int[] ys = {y + 14, y + 26, y + 38};
                graphics.fillPolygon(xs, ys, 3);
            }
        }
    }

    /**
     * Fetches the real playurl for a multi-part placeholder on the worker thread and folds the
     * quality into the existing selection entry, so the user sees "P4 · 1080P · H.264" before
     * pressing save. Selection changes that happen while that request runs are ignored.
     */
    private void loadVariantIfNeeded(VideoInfo.Variant variant) {
        if (!variant.needsLoad()) {
            return;
        }
        String part = variant.part.replace(" · ", "");
        status.setText("正在解析" + part + "…");
        final long requested = partLoads.incrementAndGet();
        worker.submit(() -> {
            try {
                VideoInfo loaded = new VideoResolver(info == null ? "" : info.biliCookie)
                    .loadBiliPart(info, variant);
                SwingUtilities.invokeLater(() -> {
                    // Another part was picked while this request ran, or the entry is already
                    // filled: either way this result is stale and must not overwrite anything.
                    if (requested != partLoads.get() || !variant.needsLoad()) {
                        return;
                    }
                    variant.urls.addAll(loaded.variants.get(0).urls);
                    variant.audioUrls.addAll(loaded.variants.get(0).audioUrls);
                    variant.width = loaded.variants.get(0).width;
                    variant.height = loaded.variants.get(0).height;
                    variant.hevc = loaded.variants.get(0).hevc;
                    variant.bytes = loaded.variants.get(0).bytes;
                    if (!busy && !downloading) {
                        status.setText("已获取作品");
                    }
                    quality.repaint();
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (!busy && !downloading) {
                        status.setText(part + " 暂不可用：" + error.getMessage());
                    }
                });
            }
        });
    }

    private void download(boolean images) {
        if (info == null || busy) {
            return;
        }
        VideoInfo selected = info;
        List<Integer> picks;
        if (images) {
            picks = selection(galleryList.getSelectedIndices(), selected.images.size());
        } else {
            int qualityIndex = quality.getSelectedIndex();
            if (qualityIndex < 0 || qualityIndex >= selected.variants.size()) {
                qualityIndex = 0;
            }
            picks = new ArrayList<>();
            picks.add(qualityIndex);
        }
        Path destination = Paths.get(directory.getText());
        busy = true;
        downloading = true;
        input.setEditable(false);
        analyze.setEnabled(false);
        videoButton.setEnabled(false);
        imageButton.setEnabled(false);
        progress.setVisible(true);
        progress.setIndeterminate(true);
        cancelButton.setEnabled(true);
        cancelButton.setVisible(true);
        task = worker.submit(() -> {
            String outcome;
            try {
                DesktopDownload.DownloadResult result = images
                    ? DesktopDownload.saveImages(selected, picks, destination,
                        text -> SwingUtilities.invokeLater(() -> status.setText(text)))
                    : DesktopDownload.saveVideos(selected, picks, destination,
                        text -> SwingUtilities.invokeLater(() -> status.setText(text)));
                SwingUtilities.invokeLater(() -> {
                    for (Path path : result.files) {
                        addHistory(selected.title, path);
                    }
                });
                if (result.files.isEmpty() && !result.failures.isEmpty()) {
                    outcome = "下载失败 · " + result.failures.size() + " 个文件未保存（" + result.failures.get(0) + "）";
                } else {
                    outcome = "已保存到本地 · " + result.files.size() + " 个文件";
                    if (result.silentMotionCount > 0) {
                        outcome += "；" + result.silentMotionCount + " 段实况源无音轨，已静音保存";
                    }
                    if (!result.failures.isEmpty()) {
                        outcome += "；" + result.failures.size() + " 个文件失败（" + result.failures.get(0) + "）";
                    }
                }
            } catch (CancellationException error) {
                outcome = "已取消；已完成的图片保留";
            } catch (Exception error) {
                outcome = "下载失败：" + error.getMessage();
            }
            String message = outcome;
            SwingUtilities.invokeLater(() -> {
                finishDownload(message);
            });
        });
    }

    private void updateBiliAccount() {
        biliAccount.setText("B站登录");
        if (!settings.getProperty("biliCookie", "").isEmpty()) {
            biliAccount.setText("B站已登录");
        }
    }

    private void manageBiliAccount() {
        if (busy) {
            message("请等待当前任务完成");
            return;
        }
        if (!settings.getProperty("biliCookie", "").isEmpty()) {
            Object[] options = new Object[] {"重新登录", "退出登录", "取消"};
            int choice = JOptionPane.showOptionDialog(this, "管理B站登录状态", "B站账号",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (choice < 0 || choice == 2) {
                return;
            }
            if (!storeBiliCookie("")) {
                return;
            }
            changed();
            if (choice == 1) {
                return;
            }
        }
        if (loginDialog != null && loginDialog.isDisplayable()) {
            loginDialog.toFront();
            return;
        }
        loginDialog = new BiliLoginDialog(this, cookie -> {
            if (storeBiliCookie(cookie)) {
                status.setText("B站登录成功，正在刷新可用画质");
                if (!input.getText().trim().isEmpty()) {
                    resolve();
                }
            }
        });
        loginDialog.setVisible(true);
    }

    private boolean storeBiliCookie(String cookie) {
        settings.setProperty("biliCookie", cookie);
        updateBiliAccount();
        try (java.io.OutputStream stream = Files.newOutputStream(dataDirectory.resolve("settings.properties"))) {
            settings.store(stream, "Free HD Download");
            return true;
        } catch (Exception error) {
            message("无法保存B站登录状态，请检查应用数据目录权限");
            return false;
        }
    }

    private void finishDownload(String message) {
        busy = false;
        downloading = false;
        input.setEditable(true);
        analyze.setEnabled(true);
        videoButton.setEnabled(true);
        imageButton.setEnabled(true);
        progress.setVisible(false);
        cancelButton.setVisible(false);
        status.setText(message);
    }

    private String exportText() {
        if (info == null) {
            return "";
        }
        if (info.title.equals(info.description)) {
            return info.title;
        }
        return info.title + "\n\n" + info.description;
    }

    private void saveText() {
        if (info == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser(directory.getText());
        chooser.setSelectedFile(new java.io.File(DesktopDownload.safeName(info.title) + ".txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = chooser.getSelectedFile().toPath();
        if (Files.exists(target)) {
            if (JOptionPane.showConfirmDialog(this, "文件已存在，覆盖？", "保存 TXT", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            Files.write(target, exportText().getBytes(StandardCharsets.UTF_8));
            addHistory(info.title, target);
            status.setText("文字已保存");
        } catch (Exception error) {
            message("保存失败：" + error.getMessage());
        }
    }

    private void addHistory(String title, Path path) {
        try {
            history.add(title, path);
        } catch (Exception error) {
            message("无法保存下载记录：" + error.getMessage());
        }
        renderHistory();
    }

    private void readHistory() {
        try {
            history.load();
        } catch (Exception ignored) {
            status.setText("下载记录无法读取，仍可正常下载");
        }
        renderHistory();
    }

    private void renderHistory() {
        historyModel.clear();
        for (int index = 0; index < history.size(); index++) {
            String row = history.row(index);
            if (row != null) {
                historyModel.addElement(row);
            }
        }
    }

    private void openHistory() {
        int selected = historyList.getSelectedIndex();
        if (selected < 0) {
            message("请先选择一条下载记录");
            return;
        }
        try {
            Desktop.getDesktop().open(history.pathAt(selected).toFile());
        } catch (Exception error) {
            message("文件已移动、删除或没有关联的打开程序");
        }
    }

    private void message(String text) {
        JOptionPane.showMessageDialog(this, text, "无水印下载", JOptionPane.INFORMATION_MESSAGE);
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    private static JPanel flow() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panel.setOpaque(false);
        return panel;
    }

    private static JButton button(String label, boolean primary) {
        JButton button = new JButton(label);
        button.setFocusPainted(false);
        button.setMargin(new Insets(9, 16, 9, 16));
        if (primary) {
            button.setForeground(GREEN);
            button.setFont(button.getFont().deriveFont(Font.BOLD));
        }
        return button;
    }
}
