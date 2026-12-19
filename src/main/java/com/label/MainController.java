package com.label;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

public class MainController {

    // === Fetch tab ===
    @FXML private Button btnFetch;
    @FXML private Button btnPrintSelected;
    @FXML private Button btnPrintedWaybills;
    @FXML private Label fetchStatusLabel;
    @FXML private Label sessionStatusLabel;
    @FXML private Label printerStatusLabel;
    @FXML private ProgressBar progressBar;
    @FXML private TableView<WaybillItem> waybillTable;
    @FXML private TableColumn<WaybillItem, Void> sequenceCol;
    @FXML private TableColumn<WaybillItem, Boolean> selectCol;
    @FXML private TableColumn<WaybillItem, String> waybillCol;
    @FXML private TableColumn<WaybillItem, String> recipientCol;
    @FXML private TableColumn<WaybillItem, String> addressCol;
    @FXML private TableColumn<WaybillItem, String> orderNumberCol;
    @FXML private TableColumn<WaybillItem, String> remarkCol;
    @FXML private TableColumn<WaybillItem, String> waybillCreatedTimeCol;
    @FXML private TableColumn<WaybillItem, String> orderCreatedTimeCol;
    @FXML private TableColumn<WaybillItem, String> lastGenTimeCol;
    @FXML private TableColumn<WaybillItem, String> statusCol;
    @FXML private TableColumn<WaybillItem, Void> actionCol;
    @FXML private Button btnSelectUnprinted;
    @FXML private TextArea logArea;
    @FXML private SplitPane waybillLogSplitPane;
    @FXML private DatePicker waybillDateFrom;
    @FXML private ComboBox<String> waybillHourFrom;
    @FXML private ComboBox<String> waybillMinuteFrom;
    @FXML private DatePicker waybillDateTo;
    @FXML private ComboBox<String> waybillHourTo;
    @FXML private ComboBox<String> waybillMinuteTo;
    @FXML private DatePicker orderDateFrom;
    @FXML private ComboBox<String> orderHourFrom;
    @FXML private ComboBox<String> orderMinuteFrom;
    @FXML private DatePicker orderDateTo;
    @FXML private ComboBox<String> orderHourTo;
    @FXML private ComboBox<String> orderMinuteTo;
    @FXML private TextField keywordField;
    @FXML private ComboBox<String> printFilterBox;
    @FXML private ComboBox<String> pageSizeBox;
    @FXML private ComboBox<String> orderQuickRange;
    @FXML private ComboBox<String> waybillQuickRange;
    @FXML private Button previousPageButton;
    @FXML private Button nextPageButton;
    @FXML private Label pageLabel;
    @FXML private Label totalCountLabel;
    @FXML private Label selectedCountLabel;

    // === Print tab ===
    @FXML private ComboBox<String> printerComboBox;
    @FXML private Label printTabPrinterLabel;
    @FXML private Button btnSelectPrintFolder;
    @FXML private Button btnPrint;
    @FXML private Label printFolderLabel;
    @FXML private TableView<PdfFileItem> pdfTable;
    @FXML private TableColumn<PdfFileItem, Boolean> pdfSelectCol;
    @FXML private TableColumn<PdfFileItem, String> pdfNameCol;

    @FXML private TabPane tabPane;

    private ApiClient apiClient;
    private final PauseTransition sessionRefreshTimer = new PauseTransition();
    private Task<Void> sessionRefreshTask;
    private List<String> lastPrintedWaybills = List.of();
    private final ObservableList<WaybillItem> waybillItems = FXCollections.observableArrayList();
    private final ObservableList<WaybillItem> selectedItems = FXCollections.observableArrayList();
    private final Map<Long, WaybillItem> selectedById = new LinkedHashMap<>();
    private int currentPage = 0;
    private long totalItems = 0;
    private ApiClient.WaybillQuery activeQuery;
    private boolean loadingPage = false;
    private boolean processing = false;
    private long requestVersion = 0;
    private final ObservableList<PdfFileItem> pdfItems = FXCollections.observableArrayList();
    private File selectedPrintFolder;

    public void setApiClient(ApiClient client) {
        this.apiClient = client;
        sessionRefreshTimer.setOnFinished(event -> refreshSession());
        scheduleSessionRefresh(client.getRefreshDelaySeconds());
        loadPage(0, buildQuery(0));
    }

    private void scheduleSessionRefresh(long delaySeconds) {
        sessionRefreshTimer.setDuration(Duration.seconds(delaySeconds));
        sessionRefreshTimer.playFromStart();
    }

    void stopSessionRefresh() {
        sessionRefreshTimer.stop();
        if (sessionRefreshTask != null) sessionRefreshTask.cancel();
    }

    private void refreshSession() {
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                apiClient.refreshSession();
                return null;
            }
        };
        sessionRefreshTask = task;
        task.setOnSucceeded(event -> finishSessionRefresh(null));
        task.setOnFailed(event -> finishSessionRefresh(task.getException()));
        Thread thread = new Thread(task, "printer-session-refresh");
        thread.setDaemon(true);
        thread.start();
    }

    private void finishSessionRefresh(Throwable failure) {
        sessionRefreshTask = null;
        sessionStatusLabel.setTooltip(failure == null ? null : new Tooltip(safeMessage(failure)));
        if (apiClient.getUserId() == null) {
            sessionStatusLabel.setText("登录已失效，请重新登录");
            return;
        }
        long delaySeconds = apiClient.getRefreshDelaySeconds();
        if (failure == null) {
            sessionStatusLabel.setText("登录已续期");
        } else {
            sessionStatusLabel.setText("登录续期失败，稍后重试");
            delaySeconds = Math.min(delaySeconds, 60);
        }
        scheduleSessionRefresh(delaySeconds);
    }

    @FXML
    public void initialize() {
        waybillLogSplitPane.setDividerPositions(0.78);
        sequenceCol.setReorderable(false);
        sequenceCol.setCellFactory(column -> new CopyableTableCell<>() {
            @Override
            protected String formatItem(Void item) {
                return Integer.toString(currentPage * Integer.parseInt(pageSizeBox.getValue()) + getIndex() + 1);
            }
        });

        selectCol.setCellValueFactory(cellData -> cellData.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        waybillCol.setCellValueFactory(cellData -> cellData.getValue().waybillIdProperty());
        recipientCol.setCellValueFactory(cellData -> cellData.getValue().recipientNameProperty());
        addressCol.setCellValueFactory(cellData -> cellData.getValue().recipientAddressProperty());
        orderNumberCol.setCellValueFactory(cellData -> cellData.getValue().orderNumbersProperty());
        remarkCol.setCellValueFactory(cellData -> cellData.getValue().remarksProperty());
        waybillCreatedTimeCol.setCellValueFactory(cellData -> cellData.getValue().waybillCreatedTimeProperty());
        orderCreatedTimeCol.setCellValueFactory(cellData -> cellData.getValue().orderCreatedTimeProperty());
        lastGenTimeCol.setCellValueFactory(cellData -> cellData.getValue().lastGenTimeProperty());
        statusCol.setCellValueFactory(cellData -> cellData.getValue().statusProperty());
        for (TableColumn<WaybillItem, String> column : List.of(orderNumberCol, waybillCol, recipientCol,
                addressCol, remarkCol, waybillCreatedTimeCol, orderCreatedTimeCol, lastGenTimeCol, statusCol)) {
            column.setCellFactory(ignored -> new CopyableTableCell<>());
        }
        actionCol.setSortable(false);
        actionCol.setReorderable(false);
        actionCol.setCellFactory(column -> new TableCell<>() {
            private final Button generateButton = new Button("生成");
            private final Button printButton = new Button("打印");
            private final HBox buttons = new HBox(4, generateButton, printButton);

            {
                generateButton.setOnAction(event -> {
                    WaybillItem row = getTableView().getItems().get(getIndex());
                    runGenerateTask(List.of(row));
                });
                printButton.setOnAction(event -> {
                    if (!hasSelectedPrinter()) {
                        showAlert("请先选择打印机");
                        return;
                    }
                    WaybillItem row = getTableView().getItems().get(getIndex());
                    onPrintItems(List.of(row));
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : buttons);
            }
        });
        waybillTable.setItems(waybillItems);
        waybillTable.setSortPolicy(table -> {
            if (apiClient != null && !loadingPage) loadPage(0, buildQuery(0));
            return true;
        });

        printFilterBox.getItems().addAll("全部", "未打印", "已打印", "未生成", "已生成");
        printFilterBox.setValue("未打印");
        pageSizeBox.getItems().addAll("20", "50", "100", "200");
        pageSizeBox.setValue("20");
        pageSizeBox.valueProperty().addListener((obs, oldValue, newValue) -> {
            if (apiClient != null && newValue != null) loadPage(0, buildQuery(0));
        });
        orderQuickRange.getItems().addAll("近3天", "近7天", "近一个月");
        waybillQuickRange.getItems().addAll("近3天", "近7天", "近一个月");

        pdfSelectCol.setCellValueFactory(cellData -> cellData.getValue().selectedProperty());
        pdfSelectCol.setCellFactory(CheckBoxTableCell.forTableColumn(pdfSelectCol));
        pdfNameCol.setCellValueFactory(cellData -> cellData.getValue().nameProperty());
        pdfNameCol.setCellFactory(column -> new CopyableTableCell<>());
        pdfTable.setItems(pdfItems);

        printerComboBox.valueProperty().addListener((obs, oldValue, newValue) -> {
            if (newValue != null && !newValue.isBlank()) {
                PrinterPreferences.setLastPrinter(newValue);
            }
            updatePrinterLabels();
        });

        loadPrinters();
        initTimeCombos();
    }

    private void initTimeCombos() {
        List<String> hours = new ArrayList<>();
        List<String> minutes = new ArrayList<>();
        for (int i = 0; i < 24; i++) hours.add(String.format("%02d", i));
        for (int i = 0; i < 60; i++) minutes.add(String.format("%02d", i));

        for (ComboBox<String> cb : new ComboBox[]{waybillHourFrom, waybillHourTo, orderHourFrom, orderHourTo}) {
            cb.getItems().addAll(hours);
            cb.setValue("00");
            cb.setVisibleRowCount(12);
        }
        for (ComboBox<String> cb : new ComboBox[]{waybillMinuteFrom, waybillMinuteTo, orderMinuteFrom, orderMinuteTo}) {
            cb.getItems().addAll(minutes);
            cb.setValue("00");
            cb.setVisibleRowCount(12);
        }
    }

    // ==================== 分页查询 ====================

    private ApiClient.WaybillQuery buildQuery(int page) {
        String sortBy = "waybillCreatedAt";
        String direction = "desc";
        if (!waybillTable.getSortOrder().isEmpty()) {
            TableColumn<WaybillItem, ?> column = waybillTable.getSortOrder().get(0);
            if (column == sequenceCol) sortBy = "sequence";
            else if (column == orderNumberCol) sortBy = "orderNumber";
            else if (column == waybillCol) sortBy = "waybillId";
            else if (column == recipientCol) sortBy = "recipientName";
            else if (column == addressCol) sortBy = "recipientAddress";
            else if (column == remarkCol) sortBy = "remark";
            else if (column == waybillCreatedTimeCol) sortBy = "waybillCreatedAt";
            else if (column == orderCreatedTimeCol) sortBy = "orderCreatedAt";
            else if (column == lastGenTimeCol) sortBy = "lastGeneratedAt";
            else if (column == statusCol) sortBy = "printStatus";
            direction = column.getSortType() == TableColumn.SortType.ASCENDING ? "asc" : "desc";
        }
        String filter = switch (printFilterBox.getValue()) {
            case "未打印" -> "UNPRINTED";
            case "已打印" -> "PRINTED";
            case "未生成" -> "NOT_GENERATED";
            case "已生成" -> "GENERATED";
            default -> "ALL";
        };
        return new ApiClient.WaybillQuery(page, Integer.parseInt(pageSizeBox.getValue()),
                keywordField.getText().trim(), filter,
                dateTimeParam(orderDateFrom, orderHourFrom, orderMinuteFrom),
                dateTimeParam(orderDateTo, orderHourTo, orderMinuteTo),
                dateTimeParam(waybillDateFrom, waybillHourFrom, waybillMinuteFrom),
                dateTimeParam(waybillDateTo, waybillHourTo, waybillMinuteTo), sortBy, direction);
    }

    private static String dateTimeParam(DatePicker date, ComboBox<String> hour, ComboBox<String> minute) {
        LocalDateTime value = combineDateTime(date.getValue(), hour.getValue(), minute.getValue());
        return value == null ? null : value.toString();
    }

    private void loadPage(int page, ApiClient.WaybillQuery query) {
        if (apiClient == null) return;
        if (processing) return;
        if (query.orderFrom() != null && query.orderTo() != null && query.orderFrom().compareTo(query.orderTo()) > 0
                || query.waybillFrom() != null && query.waybillTo() != null
                && query.waybillFrom().compareTo(query.waybillTo()) > 0) {
            showAlert("开始时间不能晚于结束时间");
            return;
        }
        long version = ++requestVersion;
        loadingPage = true;
        btnFetch.setDisable(true);
        waybillTable.setDisable(true);
        previousPageButton.setDisable(true);
        nextPageButton.setDisable(true);
        fetchStatusLabel.setText("正在查询...");
        Task<ApiClient.WaybillPage> task = new Task<>() {
            @Override protected ApiClient.WaybillPage call() throws Exception {
                return apiClient.fetchWaybillPage(query);
            }
        };
        task.setOnSucceeded(event -> {
            if (version != requestVersion) return;
            ApiClient.WaybillPage result = task.getValue();
            activeQuery = query;
            currentPage = page;
            totalItems = result.total();
            List<WaybillItem> rows = new ArrayList<>();
            for (WaybillData data : result.items()) {
                WaybillItem chosen = selectedById.get(data.id);
                WaybillItem item = chosen != null ? chosen : new WaybillItem(data);
                if (chosen == null) watchSelection(item);
                rows.add(item);
            }
            waybillItems.setAll(rows);
            finishPageLoad();
        });
        task.setOnFailed(event -> {
            if (version != requestVersion) return;
            fetchStatusLabel.setText("查询失败：" + safeMessage(task.getException()));
            loadingPage = false;
            btnFetch.setDisable(false);
            waybillTable.setDisable(false);
            updatePagination();
        });
        new Thread(task, "waybill-page").start();
    }

    private void finishPageLoad() {
        loadingPage = false;
        btnFetch.setDisable(false);
        waybillTable.setDisable(false);
        fetchStatusLabel.setText("共 " + totalItems + " 条，当前 " + waybillItems.size() + " 条");
        updatePagination();
        updateFetchActionState();
    }

    private void updatePagination() {
        long pages = Math.max(1, (totalItems + Integer.parseInt(pageSizeBox.getValue()) - 1)
                / Integer.parseInt(pageSizeBox.getValue()));
        totalCountLabel.setText("共 " + totalItems + " 条");
        pageLabel.setText("第 " + (currentPage + 1) + " / " + pages + " 页");
        previousPageButton.setDisable(loadingPage || currentPage == 0);
        nextPageButton.setDisable(loadingPage || currentPage + 1 >= pages);
    }

    private void watchSelection(WaybillItem item) {
        item.selectedProperty().addListener((obs, wasSelected, isSelected) -> {
            Long id = item.getWaybillDataId();
            if (id == null) return;
            if (isSelected) {
                selectedById.put(id, item);
                if (!selectedItems.contains(item)) selectedItems.add(item);
            } else {
                selectedById.remove(id);
                selectedItems.remove(item);
            }
            selectedCountLabel.setText("已选中 " + selectedItems.size() + " 条");
            updateFetchActionState();
        });
    }

    @FXML private void onPreviousPage() { loadPage(currentPage - 1, activeQuery.withPage(currentPage - 1)); }
    @FXML private void onNextPage() { loadPage(currentPage + 1, activeQuery.withPage(currentPage + 1)); }

    private void runGenerateTask(List<WaybillItem> selected) {
        Logger.info("开始生成面单 PDF，共 " + selected.size() + " 条");
        btnFetch.setDisable(true);
        btnPrintSelected.setDisable(true);
        processing = true;
        waybillTable.setDisable(true);
        pageSizeBox.setDisable(true);
        progressBar.setVisible(true);
        progressBar.setProgress(0);
        logArea.clear();

        File outputDir = getPdfOutputDir();
        Logger.info("输出目录: " + outputDir.getAbsolutePath());

        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                int success = 0;
                int total = selected.size();
                PdfGenerator generator = new PdfGenerator();
                YundaPdfGenerator yundaGenerator = new YundaPdfGenerator();

                for (int i = 0; i < total; i++) {
                    WaybillItem item = selected.get(i);
                    try {
                        Logger.info("开始处理面单 [" + (i+1) + "/" + total + "]: " + item.getWaybillId());

                        setItemStatus(item, "生成中");
                        Platform.runLater(() -> item.setPdfStatus("生成中"));
                        File pdfFile = generatePdfForItem(item, outputDir, generator, yundaGenerator);
                        markGenerated(item, pdfFile);
                        appendLog("✓ " + pdfFile.getName() + "：PDF 生成成功\n");
                        success++;
                    } catch (Exception ex) {
                        Logger.error("处理面单失败: " + item.getWaybillId(), ex);
                        setItemStatus(item, "生成失败");
                        Platform.runLater(() -> item.setPdfStatus("生成失败：" + safeMessage(ex)));
                        appendLog("✗ " + item.getWaybillId() + " - " + safeMessage(ex) + "\n");
                    }

                    final int idx = i;
                    Platform.runLater(() -> progressBar.setProgress((double) (idx + 1) / total));
                }
                Logger.info("PDF 生成任务完成，成功: " + success + "/" + total);
                return success;
            }
        };

        task.setOnSucceeded(ev -> {
            int ok = task.getValue();
            fetchStatusLabel.setText("完成！成功生成 " + ok + " / " + selected.size() + " 个 PDF");
            logArea.appendText("\nPDF 保存位置：" + outputDir.getAbsolutePath() + "\n");
            progressBar.setProgress(1);
            progressBar.setVisible(false);
            waybillTable.setDisable(false);
            pageSizeBox.setDisable(false);
            processing = false;
            btnFetch.setDisable(false);
            updateFetchActionState();
        });

        task.setOnFailed(ev -> {
            logArea.appendText("错误：" + task.getException().getMessage() + "\n");
            progressBar.setVisible(false);
            waybillTable.setDisable(false);
            pageSizeBox.setDisable(false);
            processing = false;
            btnFetch.setDisable(false);
            updateFetchActionState();
        });

        new Thread(task).start();
    }

    @FXML
    private void onPrintSelected() {
        List<WaybillItem> selected = getSelectedWaybills();
        if (selected.isEmpty()) {
            showAlert("请至少勾选一条面单数据");
            return;
        }
        onPrintItems(selected);
    }

    private List<WaybillItem> getSelectedWaybills() {
        return List.copyOf(selectedItems);
    }

    private void onPrintItems(List<WaybillItem> selected) {
        if (!hasSelectedPrinter()) {
            showAlert("请先选择打印机");
            return;
        }

        String printer = printerComboBox.getValue();
        File outputDir = getPdfOutputDir();
        setWaybillActionsDisabled(true);
        processing = true;
        pageSizeBox.setDisable(true);
        progressBar.setVisible(true);
        progressBar.setProgress(0);
        logArea.clear();

        Task<List<WaybillItem>> task = new Task<>() {
            @Override
            protected List<WaybillItem> call() {
                List<WaybillItem> printedSuccessfully = new ArrayList<>();
                for (int i = 0; i < selected.size(); i++) {
                    WaybillItem item = selected.get(i);
                    boolean printStarted = false;
                    try {
                        File pdfFile = resolvePdfFile(item);
                        if (!pdfFile.isFile()) {
                            setItemStatus(item, "生成中");
                            Platform.runLater(() -> item.setPdfStatus("生成中"));
                            pdfFile = generatePdfForItem(item, outputDir, new PdfGenerator(), new YundaPdfGenerator());
                            markGenerated(item, pdfFile);
                            appendLog("✓ " + pdfFile.getName() + "：PDF 生成成功\n");
                        } else {
                            item.attachPdfFile(pdfFile);
                            Platform.runLater(() -> item.setPdfStatus("PDF已存在"));
                        }

                        setItemStatus(item, "打印中");
                        Platform.runLater(() -> item.setPrintResult("打印中"));
                        printStarted = true;
                        PdfPrinter.printPdf(pdfFile, printer);
                        markPrinted(item);
                        appendLog("✓ " + pdfFile.getName() + "：打印成功\n");
                        printedSuccessfully.add(item);
                    } catch (Exception ex) {
                        if (printStarted) {
                            markPrintFailed(item);
                        }
                        setItemStatus(item, printStarted ? "打印失败" : "生成失败");
                        if (!printStarted) Platform.runLater(() -> item.setPdfStatus("生成失败：" + safeMessage(ex)));
                        else Platform.runLater(() -> item.setPrintResult("打印失败：" + safeMessage(ex)));
                        appendLog("✗ " + item.getWaybillId() + " - " + safeMessage(ex) + "\n");
                    }
                    final int index = i;
                    Platform.runLater(() -> progressBar.setProgress((double) (index + 1) / selected.size()));
                }
                return printedSuccessfully;
            }
        };
        task.setOnSucceeded(event -> {
            progressBar.setVisible(false);
            waybillTable.setDisable(false);
            pageSizeBox.setDisable(false);
            processing = false;
            btnFetch.setDisable(false);
            List<WaybillItem> printed = task.getValue();
            printed.forEach(item -> item.setSelected(false));
            updateFetchActionState();
            showPrintResult(printed, selected.size());
        });
        task.setOnFailed(event -> {
            progressBar.setVisible(false);
            waybillTable.setDisable(false);
            pageSizeBox.setDisable(false);
            processing = false;
            btnFetch.setDisable(false);
            updateFetchActionState();
            showAlert("打印错误：" + safeMessage(task.getException()));
        });
        new Thread(task).start();
    }

    private void showPrintResult(List<WaybillItem> printed, int total) {
        String summary = "已提交打印 " + printed.size() + " / " + total + " 张";
        List<String> waybills = printed.stream()
                .map(WaybillItem::getWaybillId)
                .map(String::strip)
                .filter(number -> !number.isEmpty())
                .toList();
        if (waybills.isEmpty()) {
            showAlert(summary);
            return;
        }
        lastPrintedWaybills = waybills;
        btnPrintedWaybills.setDisable(false);
        showPrintedWaybills(summary);
    }

    @FXML
    private void onShowPrintedWaybills() {
        showPrintedWaybills("最近一次打印提交成功的单号");
    }

    private void showPrintedWaybills(String summary) {
        List<String> waybills = lastPrintedWaybills;
        TextArea numbers = new TextArea(String.join("\n", waybills));
        numbers.setEditable(false);
        numbers.setPrefColumnCount(34);
        numbers.setPrefRowCount(Math.max(4, Math.min(waybills.size(), 12)));
        Label exportStatus = new Label();
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(btnPrintedWaybills.getScene().getWindow());
        dialog.setTitle("打印单号");
        dialog.setHeaderText(summary + " · 共 " + waybills.size() + " 个单号");
        dialog.setResizable(true);
        DialogPane pane = dialog.getDialogPane();
        pane.setContent(new VBox(8, numbers, exportStatus));
        ButtonType copy = new ButtonType("一键复制");
        ButtonType save = new ButtonType("保存 TXT");
        pane.getButtonTypes().addAll(copy, save, ButtonType.CLOSE);
        ((Button) pane.lookupButton(ButtonType.CLOSE)).setText("关闭");
        pane.lookupButton(copy).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            ClipboardContent content = new ClipboardContent();
            content.putString(numbers.getText());
            exportStatus.setText(Clipboard.getSystemClipboard().setContent(content)
                    ? "已复制 " + waybills.size() + " 个单号" : "写入剪贴板失败，请重试");
        });
        pane.lookupButton(save).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            FileChooser chooser = new FileChooser();
            chooser.setTitle("保存打印单号");
            chooser.setInitialFileName("快递单号.txt");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("文本文件", "*.txt"));
            File file = chooser.showSaveDialog(pane.getScene().getWindow());
            if (file == null) return;
            try {
                Files.writeString(file.toPath(), String.join(System.lineSeparator(), waybills), StandardCharsets.UTF_8);
                exportStatus.setText("已保存 " + waybills.size() + " 个单号");
            } catch (IOException ex) {
                exportStatus.setText("保存失败：" + safeMessage(ex));
            }
        });
        dialog.showAndWait();
    }

    @FXML
    private void onSelectAll() {
        if (processing || activeQuery == null || totalItems == 0) return;
        ApiClient.WaybillQuery snapshot = activeQuery.withSize(200);
        long selectionVersion = requestVersion;
        processing = true;
        btnFetch.setDisable(true);
        btnPrintSelected.setDisable(true);
        pageSizeBox.setDisable(true);
        fetchStatusLabel.setText("正在选中全部查询结果...");
        Task<List<WaybillData>> task = new Task<>() {
            @Override protected List<WaybillData> call() throws Exception {
                List<WaybillData> result = new ArrayList<>();
                long expected = totalItems;
                for (int page = 0; page * 200L < expected; page++) {
                    ApiClient.WaybillPage response = apiClient.fetchWaybillPage(snapshot.withPage(page));
                    expected = response.total();
                    if (response.items().isEmpty()) break;
                    result.addAll(response.items());
                }
                return result;
            }
        };
        task.setOnSucceeded(event -> {
            if (selectionVersion != requestVersion) {
                btnFetch.setDisable(false);
                processing = false;
                pageSizeBox.setDisable(false);
                updateFetchActionState();
                return;
            }
            for (WaybillData data : task.getValue()) {
                WaybillItem item = selectedById.get(data.id);
                if (item == null) {
                    item = waybillItems.stream().filter(row -> data.id.equals(row.getWaybillDataId()))
                            .findFirst().orElseGet(() -> new WaybillItem(data));
                    if (!waybillItems.contains(item)) watchSelection(item);
                }
                item.setSelected(true);
            }
            btnFetch.setDisable(false);
            processing = false;
            pageSizeBox.setDisable(false);
            updateFetchActionState();
            fetchStatusLabel.setText("已选中全部查询结果，共 " + selectedItems.size() + " 条");
        });
        task.setOnFailed(event -> {
            btnFetch.setDisable(false);
            processing = false;
            pageSizeBox.setDisable(false);
            updateFetchActionState();
            fetchStatusLabel.setText("全选失败：" + safeMessage(task.getException()));
        });
        new Thread(task, "waybill-select-all").start();
    }

    @FXML
    private void onDeselectAll() {
        if (processing) return;
        List.copyOf(selectedItems).forEach(i -> i.setSelected(false));
    }

    @FXML
    private void onSelectUnprinted() {
        if (processing) return;
        waybillItems.forEach(i -> i.setSelected(!"已打印".equals(i.getStatus())));
    }

    @FXML
    private void onFilter() {
        loadPage(0, buildQuery(0));
    }

    @FXML
    private void onClearFilter() {
        if (processing) return;
        keywordField.clear();
        printFilterBox.setValue("未打印");
        orderQuickRange.setValue(null);
        waybillQuickRange.setValue(null);
        waybillDateFrom.setValue(null);
        waybillHourFrom.setValue(null);
        waybillMinuteFrom.setValue(null);
        waybillDateTo.setValue(null);
        waybillHourTo.setValue(null);
        waybillMinuteTo.setValue(null);
        orderDateFrom.setValue(null);
        orderHourFrom.setValue(null);
        orderMinuteFrom.setValue(null);
        orderDateTo.setValue(null);
        orderHourTo.setValue(null);
        orderMinuteTo.setValue(null);
        loadingPage = true;
        waybillTable.getSortOrder().clear();
        loadingPage = false;
        loadPage(0, buildQuery(0));
    }

    @FXML private void onWaybillQuickRange() {
        applyQuickRange(waybillQuickRange.getValue(), waybillDateFrom, waybillHourFrom,
                waybillMinuteFrom, waybillDateTo, waybillHourTo, waybillMinuteTo);
    }

    @FXML private void onOrderQuickRange() {
        applyQuickRange(orderQuickRange.getValue(), orderDateFrom, orderHourFrom,
                orderMinuteFrom, orderDateTo, orderHourTo, orderMinuteTo);
    }

    private void applyQuickRange(String choice, DatePicker fromDate, ComboBox<String> fromHour,
                                 ComboBox<String> fromMinute, DatePicker toDate,
                                 ComboBox<String> toHour, ComboBox<String> toMinute) {
        if (choice == null) return;
        LocalDateTime end = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        LocalDateTime start = switch (choice) {
            case "近3天" -> end.minusDays(3);
            case "近7天" -> end.minusDays(7);
            default -> end.minusMonths(1);
        };
        fromDate.setValue(start.toLocalDate());
        fromHour.setValue(String.format("%02d", start.getHour()));
        fromMinute.setValue(String.format("%02d", start.getMinute()));
        toDate.setValue(end.toLocalDate());
        toHour.setValue(String.format("%02d", end.getHour()));
        toMinute.setValue(String.format("%02d", end.getMinute()));
    }

    /** 将 DatePicker + 时/分 ComboBox 合并为 LocalDateTime。未选日期返回 null。 */
    private static LocalDateTime combineDateTime(LocalDate date, String hour, String minute) {
        if (date == null) return null;
        int h = hour != null ? Integer.parseInt(hour) : 0;
        int m = minute != null ? Integer.parseInt(minute) : 0;
        return LocalDateTime.of(date, LocalTime.of(h, m, 0));
    }

    private static String buildPdfInfo(String apiInfo, String parsedInfo, boolean recipient) {
        String source = hasPhoneNumber(apiInfo) || !hasText(parsedInfo) ? apiInfo : parsedInfo;
        if (!hasText(source)) return source;
        return recipient ? PrivacyMasker.maskRecipientInfo(source) : PrivacyMasker.maskSenderInfo(source);
    }

    private static boolean hasPhoneNumber(String value) {
        return value != null && value.replaceAll("[^0-9]", "").length() >= 7;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private File getPdfOutputDir() {
        File outputDir = new File(System.getProperty("user.home"), "Desktop/面单PDF");
        if (!outputDir.exists() && !outputDir.mkdirs() && !outputDir.isDirectory()) {
            throw new IllegalStateException("无法创建 PDF 输出目录: " + outputDir.getAbsolutePath());
        }
        return outputDir;
    }

    private File generatePdfForItem(WaybillItem item, File outputDir,
                                    PdfGenerator generator, YundaPdfGenerator yundaGenerator) throws Exception {
        WaybillData data = item.getData();
        if (data.printHtml == null || data.printHtml.isEmpty()) {
            throw new IllegalArgumentException("无 print_html 数据");
        }

        byte[] htmlBytes = Base64.getDecoder().decode(data.printHtml);
        String html = new String(htmlBytes, StandardCharsets.UTF_8);
        Path tmpFile = Files.createTempFile("waybill_", ".html");
        Files.write(tmpFile, html.getBytes(StandardCharsets.UTF_8));
        Logger.debug("临时 HTML 文件: " + tmpFile.toAbsolutePath());

        try {
            boolean isYunda = "YUNDA".equalsIgnoreCase(item.getExpressCode());
            WaybillData parsedData = isYunda
                    ? YundaHtmlParser.parse(tmpFile.toFile())
                    : HtmlParser.parse(tmpFile.toFile());

            parsedData.sourceFile = data.sourceFile;
            String pdfProductInfo = data.getProductInfoForPdf();
            parsedData.productInfo = pdfProductInfo;
            parsedData.orderItems = data.orderItems;
            // PDF 中脱敏，表格显示不脱敏；接口信息缺电话时保留 HTML 解析出的面单信息。
            parsedData.recipientInfo = buildPdfInfo(data.recipientInfo, parsedData.recipientInfo, true);
            parsedData.senderInfo = buildPdfInfo(data.senderInfo, parsedData.senderInfo, false);
            parsedData.fillMissingAddressesFrom(data);
            parsedData.recipientAddr = PrivacyMasker.maskPhonesInText(parsedData.recipientAddr);
            parsedData.senderAddr = PrivacyMasker.maskPhonesInText(parsedData.senderAddr);
            if (isYunda) parsedData.validateYundaRequiredFields();

            String filename = item.getWaybillId().replaceAll("[\\\\/:*?\"<>|]", "_") + ".pdf";
            File pdfFile = new File(outputDir, filename);
            Logger.info("生成 PDF: " + pdfFile.getAbsolutePath());

            boolean hasContent = (parsedData.trackingNumber != null && !parsedData.trackingNumber.isEmpty())
                    || !parsedData.hlines.isEmpty() || !parsedData.vlines.isEmpty() || !parsedData.images.isEmpty();
            if (hasContent) {
                if (isYunda) {
                    yundaGenerator.generate(parsedData, pdfFile);
                } else {
                    generator.generate(parsedData, pdfFile);
                }
            } else {
                Logger.warn("面单内容为空，使用 HTML 直接生成");
                generator.generateFromHtml(tmpFile.toFile(), pdfFile, pdfProductInfo, data.orderItems);
            }
            return pdfFile;
        } finally {
            try {
                Files.deleteIfExists(tmpFile);
            } catch (Exception ignored) {
            }
        }
    }

    private void markGenerated(WaybillItem item, File pdfFile) {
        if (item.getWaybillDataId() != null) {
            try {
                apiClient.markGenerated(item.getWaybillDataId());
            } catch (Exception ex) {
                Logger.warn("同步已生成状态失败 (id=" + item.getWaybillDataId() + "): " + ex.getMessage());
                appendLog("⚠ 同步已生成状态失败 (" + item.getWaybillId() + "): " + safeMessage(ex) + "\n");
            }
        } else {
            appendLog("⚠ 无法标记已生成：waybillDataId 为空 (" + item.getWaybillId() + ")\n");
        }
        Platform.runLater(() -> item.markGenerated(pdfFile));
    }

    private void markPrinted(WaybillItem item) {
        if (item.getWaybillDataId() != null) {
            try {
                apiClient.markPrinted(item.getWaybillDataId());
            } catch (Exception ex) {
                Logger.warn("同步打印成功状态失败 (id=" + item.getWaybillDataId() + "): " + ex.getMessage());
                appendLog("⚠ 同步打印成功状态失败 (" + item.getWaybillId() + "): " + safeMessage(ex) + "\n");
            }
        }
        Platform.runLater(item::markPrinted);
    }

    private void markPrintFailed(WaybillItem item) {
        if (item.getWaybillDataId() != null) {
            try {
                apiClient.markPrintFailed(item.getWaybillDataId());
            } catch (Exception ex) {
                Logger.warn("同步打印失败状态失败 (id=" + item.getWaybillDataId() + "): " + ex.getMessage());
                appendLog("⚠ 同步打印失败状态失败 (" + item.getWaybillId() + "): " + safeMessage(ex) + "\n");
            }
        }
        Platform.runLater(item::markPrintFailed);
    }

    private void setItemStatus(WaybillItem item, String status) {
        Platform.runLater(() -> item.setStatus(status));
    }

    private void appendLog(String message) {
        Platform.runLater(() -> logArea.appendText(message));
    }

    private File resolvePdfFile(WaybillItem item) {
        if (item.getPdfFile() != null) {
            return item.getPdfFile();
        }
        File file = new File(getPdfOutputDir(),
                item.getWaybillId().replaceAll("[\\\\/:*?\"<>|]", "_") + ".pdf");
        if (file.isFile()) {
            item.attachPdfFile(file);
            Platform.runLater(() -> item.setStatus("已生成"));
        }
        return file;
    }

    private boolean hasSelectedPrinter() {
        return printerComboBox.getValue() != null && !printerComboBox.getValue().isBlank();
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) return "未知错误";
        return throwable.getMessage() == null || throwable.getMessage().isBlank()
                ? throwable.getClass().getSimpleName()
                : throwable.getMessage();
    }

    // ==================== Print ====================

    private void loadPrinters() {
        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                return PdfPrinter.getAvailablePrinters();
            }
        };
        task.setOnSucceeded(e -> {
            List<String> printers = task.getValue();
            printerComboBox.getItems().setAll(printers);
            if (!printers.isEmpty()) {
                String lastPrinter = PrinterPreferences.getLastPrinter();
                if (lastPrinter != null && printers.contains(lastPrinter)) {
                    printerComboBox.getSelectionModel().select(lastPrinter);
                    printerStatusLabel.setText("已找到 " + printers.size() + " 台打印机");
                } else {
                    printerComboBox.getSelectionModel().selectFirst();
                    if (lastPrinter != null && !lastPrinter.isBlank()) {
                        printerStatusLabel.setText("上次打印机不可用，已切换到当前可用打印机");
                    } else {
                        printerStatusLabel.setText("已找到 " + printers.size() + " 台打印机");
                    }
                }
            } else {
                printerStatusLabel.setText("未发现可用打印机");
            }
            updatePrinterLabels();
        });
        task.setOnFailed(e -> printerStatusLabel.setText("读取打印机失败：" + safeMessage(task.getException())));
        new Thread(task).start();
    }

    @FXML
    private void onRefreshPrinters() {
        printerStatusLabel.setText("正在读取打印机...");
        loadPrinters();
    }

    private void updatePrinterLabels() {
        String printer = printerComboBox.getValue();
        printTabPrinterLabel.setText(printer == null || printer.isBlank()
                ? "请在“面单查询”页选择"
                : "当前使用：" + printer);
    }

    private void updateFetchActionState() {
        boolean hasItems = !selectedItems.isEmpty();
        btnPrintSelected.setDisable(processing || !hasItems);
    }

    private void restoreFetchActions() {
        waybillTable.setDisable(false);
        btnFetch.setDisable(false);
        updateFetchActionState();
    }

    private void setWaybillActionsDisabled(boolean disabled) {
        btnFetch.setDisable(disabled);
        btnPrintSelected.setDisable(disabled);
        waybillTable.setDisable(disabled);
    }

    @FXML
    private void onSelectPrintFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("选择包含 PDF 文件的文件夹");
        File dir = chooser.showDialog(btnSelectPrintFolder.getScene().getWindow());
        if (dir != null) {
            selectedPrintFolder = dir;
            printFolderLabel.setText(dir.getAbsolutePath());
            loadPdfFiles(dir);
        }
    }

    private void loadPdfFiles(File folder) {
        pdfItems.clear();
        File[] files = folder.listFiles((d, name) -> name.toLowerCase().endsWith(".pdf"));
        if (files != null) {
            for (File f : files) {
                pdfItems.add(new PdfFileItem(f));
            }
        }
    }

    @FXML
    private void onPdfSelectAll() {
        pdfItems.forEach(i -> i.setSelected(true));
    }

    @FXML
    private void onPdfDeselectAll() {
        pdfItems.forEach(i -> i.setSelected(false));
    }

    @FXML
    private void onPrint() {
        String printer = printerComboBox.getValue();
        if (printer == null || printer.isEmpty()) {
            showAlert("请先选择打印机");
            return;
        }

        List<PdfFileItem> selected = pdfItems.stream()
                .filter(PdfFileItem::isSelected)
                .toList();

        if (selected.isEmpty()) {
            showAlert("请至少选择一个 PDF 文件");
            return;
        }

        btnPrint.setDisable(true);
        btnSelectPrintFolder.setDisable(true);

        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                List<String> results = new ArrayList<>();
                for (PdfFileItem item : selected) {
                    try {
                        PdfPrinter.printPdf(item.getFile(), printer);
                        results.add("OK: " + item.getName());
                    } catch (Exception ex) {
                        results.add("FAIL: " + item.getName() + " — " + ex.getMessage());
                    }
                }
                return results;
            }
        };

        task.setOnSucceeded(ev -> {
            long ok = task.getValue().stream().filter(s -> s.startsWith("OK")).count();
            showAlert("打印完成！成功: " + ok + " / " + selected.size());
            btnPrint.setDisable(false);
            btnSelectPrintFolder.setDisable(false);
        });

        task.setOnFailed(ev -> {
            showAlert("打印错误: " + task.getException().getMessage());
            btnPrint.setDisable(false);
            btnSelectPrintFolder.setDisable(false);
        });

        new Thread(task).start();
    }

    private void showAlert(String msg) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("提示");
        alert.setHeaderText(null);
        alert.setContentText(msg);
        alert.showAndWait();
    }

    // ==================== PdfFileItem ====================

    public static class PdfFileItem {
        private final File file;
        private final SimpleBooleanProperty selected;
        private final SimpleStringProperty name;

        public PdfFileItem(File file) {
            this.file = file;
            this.selected = new SimpleBooleanProperty(true);
            this.name = new SimpleStringProperty(file.getName());
        }

        public File getFile() { return file; }
        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean v) { selected.set(v); }
        public SimpleBooleanProperty selectedProperty() { return selected; }
        public String getName() { return name.get(); }
        public SimpleStringProperty nameProperty() { return name; }
    }
}
