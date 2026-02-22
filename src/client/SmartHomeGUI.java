package client;

import common.ClientCallback;
import common.DeviceService;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.shape.Rectangle;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.rmi.NoSuchObjectException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SmartHomeGUI extends Application implements ClientCallback {

    private DeviceService device;
    private TextArea logArea;
    private ClientCallback callbackStub;
    private boolean callbackRegistered = false;
    private boolean syncingFromServer = false;

    private final Map<String, RoomControls> fixedRoomControls = new HashMap<>();
    private final List<BedroomControls> bedroomControls = new ArrayList<>();

    private static class RoomControls {
        ToggleButton lightToggle;
        Label lightStatus;
        Slider brightness;
        Slider temperature;
        ToggleButton doorToggle;
        Label doorStatus;
        Label fireStatus;
    }

    private static class BedroomControls extends RoomControls {
        String roomId;
    }

    private static class RoomSnapshot {
        String room;
        Boolean lightOn;
        Integer brightness;
        Integer temperature;
        Boolean doorLocked;
        Boolean fireDetected;
    }

    @Override
    public void start(Stage stage) {

        boolean connected = true;

        try {
            Registry registry = LocateRegistry.getRegistry("localhost", 1099);
            device = (DeviceService) registry.lookup("DeviceService");
        } catch (Exception e) {
            connected = false;
            showError("Cannot connect to RMI Server!");
        }

        Label title = new Label("Smart Home Dashboard");
        title.getStyleClass().add("header-title");

        Label subtitle = new Label("Live controls for rooms, lighting, climate, and safety.");
        subtitle.getStyleClass().add("header-subtitle");

        Label status = new Label(connected ? "Connected" : "Offline");
        status.getStyleClass().add("status-pill");
        status.getStyleClass().add(connected ? "status-online" : "status-offline");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        VBox titleBlock = new VBox(4, title, subtitle);
        HBox header = new HBox(12, titleBlock, spacer, status);
        header.setAlignment(Pos.CENTER_LEFT);

        FlowPane grid = new FlowPane();
        grid.setHgap(18);
        grid.setVgap(18);
        grid.getStyleClass().add("card-grid");
        grid.setPrefWrapLength(1000);

        // ---------------- BEDROOMS ----------------
        grid.getChildren().add(createBedroom("Luke's Room", "Bedroom1"));
        grid.getChildren().add(createBedroom("Alice's Room", "Bedroom2"));
        grid.getChildren().add(createBedroom("Bob's Room", "Bedroom3"));

        // ---------------- LIVING ROOM ----------------
        grid.getChildren().add(createLivingRoom());

        // ---------------- KITCHEN ----------------
        grid.getChildren().add(createKitchen());

        // ---------------- GARAGE ----------------
        grid.getChildren().add(createGarage());

        Label logTitle = new Label("Activity");
        logTitle.getStyleClass().add("section-title");

        logArea = new TextArea("System Ready...");
        logArea.setEditable(false);
        logArea.setPrefHeight(160);
        logArea.getStyleClass().add("log-area");

        if (connected) {
            registerForCallbacks();
        }

        VBox logCard = new VBox(8, logTitle, logArea);
        logCard.getStyleClass().add("card");

        VBox root = new VBox(20, header, grid, logCard);
        root.setPadding(new Insets(24));
        root.getStyleClass().add("root");

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);

        Scene scene = new Scene(scroll, 1200, 800);
        String css = SmartHomeGUI.class.getResource("ui.css").toExternalForm();
        scene.getStylesheets().add(css);

        scene.widthProperty().addListener((obs, oldV, newV) -> {
            double wrap = Math.max(340, newV.doubleValue() - 120);
            grid.setPrefWrapLength(wrap);
        });

        stage.setScene(scene);
        stage.setTitle("Smart Home Advanced System");
        stage.setOnCloseRequest(e -> unregisterFromCallbacks());
        stage.show();
    }

    // ================= BEDROOM =================
    private VBox createBedroom(String roomId, String displayName) {

        Label roomNameValue = new Label(displayName);
        roomNameValue.getStyleClass().add("bedroom-name-value");

        Button editName = new Button("\u270E");
        editName.getStyleClass().add("button-icon");
        editName.setOnAction(e -> {
            Window owner = editName.getScene() != null ? editName.getScene().getWindow() : null;
            showBedroomNameDialog(roomNameValue, owner);
        });

        HBox bedroomHeader = new HBox(8, roomNameValue, editName);
        bedroomHeader.getStyleClass().add("bedroom-title-row");
        bedroomHeader.setAlignment(Pos.CENTER_LEFT);

        ToggleButton lightToggle = new ToggleButton();
        Label lightStatus = statusBadge("Off", "status-off");
        applyToggleState(lightToggle, lightStatus, false, "Light");

        lightToggle.setOnAction(e -> {
            boolean isOn = lightToggle.isSelected();
            applyToggleState(lightToggle, lightStatus, isOn, "Light");
            String result = invokeWithOfflineFallback(
                    () -> isOn ? device.turnLightOn(roomId) : device.turnLightOff(roomId),
                    "Offline: " + roomId + " light set to " + (isOn ? "On" : "Off")
            );
            logArea.setText(result);
        });

        Slider brightness = createSlider(0, 100, 70);
        Label brightnessValue = valueLabel(brightness, "%d%%");
        brightness.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setBrightness(roomId, n.intValue()); }
            catch (Exception ignored) {}
        });
        VBox lightPanel = lampControl("Light", lightToggle, lightStatus, brightness, brightnessValue);

        Slider temperature = createSlider(16, 35, 24);
        Label temperatureValue = valueLabel(temperature, "%d\u00B0C");
        temperature.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setTemperature(roomId, n.intValue()); }
            catch (Exception ignored) {}
        });

        ToggleButton doorToggle = new ToggleButton();
        Label doorStatus = statusBadge("Unlocked", "status-warn");
        applyDoorState(doorToggle, doorStatus, false);

        doorToggle.setOnAction(e -> {
            boolean isLocked = doorToggle.isSelected();
            applyDoorState(doorToggle, doorStatus, isLocked);
            String result = invokeWithOfflineFallback(
                    () -> isLocked ? device.lockDoor(roomId) : device.unlockDoor(roomId),
                    "Offline: " + roomId + " door " + (isLocked ? "locked" : "unlocked")
            );
            logArea.setText(result);
        });

        HBox doorRow = toggleRow(doorToggle, doorStatus);

        Button sleepMode = createPrimaryButton("Sleep Mode", () -> {
            try {
                brightness.setValue(30);
                temperature.setValue(20);
                logArea.setText(device.setLightMode(roomId, "SLEEP"));
            } catch (Exception ex) {
                logArea.setText("Error!");
            }
        });
        sleepMode.setTooltip(new Tooltip("Dim lights and lower temperature"));

        VBox box = new VBox(10,
                bedroomHeader,
                labeledInput("Light", lightPanel),
                labeledInput("Temperature", row(temperature, temperatureValue)),
                labeledInput("Door", doorRow),
                sleepMode
        );

        registerBedroomControls(roomId, lightToggle, lightStatus, brightness, temperature, doorToggle, doorStatus);
        box.getStyleClass().add("card");
        box.setPrefWidth(340);
        return box;
    }

    // ================= LIVING ROOM =================
    private VBox createLivingRoom() {

        String room = "LivingRoom";
        Label title = sectionTitle("Living Room");

        ToggleButton lightToggle = new ToggleButton();
        Label lightStatus = statusBadge("Off", "status-off");
        applyToggleState(lightToggle, lightStatus, false, "Light");

        lightToggle.setOnAction(e -> {
            boolean isOn = lightToggle.isSelected();
            applyToggleState(lightToggle, lightStatus, isOn, "Light");
            String result = invokeWithOfflineFallback(
                    () -> isOn ? device.turnLightOn(room) : device.turnLightOff(room),
                    "Offline: " + room + " light set to " + (isOn ? "On" : "Off")
            );
            logArea.setText(result);
        });

        Slider brightness = createSlider(0, 100, 80);
        Label brightnessValue = valueLabel(brightness, "%d%%");
        VBox lightPanel = lampControl("Light", lightToggle, lightStatus, brightness, brightnessValue);

        Slider temperature = createSlider(16, 35, 23);
        Label temperatureValue = valueLabel(temperature, "%d\u00B0C");

        brightness.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setBrightness(room, n.intValue()); }
            catch (Exception ignored) {}
        });
        temperature.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setTemperature(room, n.intValue()); }
            catch (Exception ignored) {}
        });

        Button movieMode = createPrimaryButton("Movie Mode", () -> {
            int targetBrightness = 35;
            int targetTemperature = 22;

            applyToggleState(lightToggle, lightStatus, true, "Light");
            brightness.setValue(targetBrightness);
            temperature.setValue(targetTemperature);

            String lightResult = invokeWithOfflineFallback(
                    () -> device.turnLightOn(room),
                    "Offline: " + room + " light set to On"
            );
            String modeResult = invokeWithOfflineFallback(
                    () -> device.activateLivingMode("MOVE"),
                    "Offline: Movie mode applied"
            );
            logArea.setText(modeResult + " | " + lightResult + " | Brightness " + targetBrightness + "% | Temp " + targetTemperature + "\u00B0C");
        });
        Button partyMode = createPrimaryButton("Party Mode", () -> {
            int targetBrightness = 90;
            int targetTemperature = 20;

            applyToggleState(lightToggle, lightStatus, true, "Light");
            brightness.setValue(targetBrightness);
            temperature.setValue(targetTemperature);

            String lightResult = invokeWithOfflineFallback(
                    () -> device.turnLightOn(room),
                    "Offline: " + room + " light set to On"
            );
            String modeResult = invokeWithOfflineFallback(
                    () -> device.activateLivingMode("PARTY"),
                    "Offline: Party mode applied"
            );
            logArea.setText(modeResult + " | " + lightResult + " | Brightness " + targetBrightness + "% | Temp " + targetTemperature + "\u00B0C");
        });

        Button openCurtain = createSecondaryButton("Open Curtain", () -> {
            try { logArea.setText(device.openCurtain()); } catch (Exception ignored) {}
        });
        Button closeCurtain = createSecondaryButton("Close Curtain", () -> {
            try { logArea.setText(device.closeCurtain()); } catch (Exception ignored) {}
        });

        HBox curtainRow = row(openCurtain, closeCurtain);

        Label startTime = new Label("18:00");
        startTime.getStyleClass().add("schedule-pill-value");
        Label endTime = new Label("06:00");
        endTime.getStyleClass().add("schedule-pill-value");

        Label startsLabel = new Label("STARTS");
        startsLabel.getStyleClass().add("schedule-pill-label");
        VBox startsPill = new VBox(2, startsLabel, startTime);
        startsPill.getStyleClass().addAll("schedule-pill", "schedule-pill-clickable");

        Label endsLabel = new Label("ENDS");
        endsLabel.getStyleClass().add("schedule-pill-label");
        VBox endsPill = new VBox(2, endsLabel, endTime);
        endsPill.getStyleClass().addAll("schedule-pill", "schedule-pill-clickable");

        startsPill.setOnMouseClicked(e -> {
            Window owner = startsPill.getScene() != null ? startsPill.getScene().getWindow() : null;
            showScheduleTimeDialog(startTime, endTime, owner, true);
        });
        endsPill.setOnMouseClicked(e -> {
            Window owner = endsPill.getScene() != null ? endsPill.getScene().getWindow() : null;
            showScheduleTimeDialog(startTime, endTime, owner, false);
        });

        Button scheduleBtn = createPrimaryButton("Set", () -> {
            String result = invokeWithOfflineFallback(
                    () -> device.scheduleLight(room, startTime.getText(), endTime.getText(), true),
                    "Offline: schedule saved for " + room + " (" + startTime.getText() + " - " + endTime.getText() + ")"
            );
            logArea.setText(result);
        });
        scheduleBtn.getStyleClass().add("schedule-action-button");

        HBox scheduleBox = new HBox(8, startsPill, endsPill, scheduleBtn);
        scheduleBox.setAlignment(Pos.CENTER_LEFT);
        scheduleBox.getStyleClass().add("schedule-row");

        VBox box = new VBox(10,
                title,
                labeledInput("Light", lightPanel),
                labeledInput("Temperature", row(temperature, temperatureValue)),
                labeledInput("Modes", row(movieMode, partyMode)),
                labeledInput("Curtains", curtainRow),
                labeledInput("Schedule", scheduleBox)
        );

        registerFixedRoomControls(room, lightToggle, lightStatus, brightness, temperature, null, null, null);
        box.getStyleClass().add("card");
        box.setPrefWidth(520);
        return box;
    }

    // ================= KITCHEN =================
    private VBox createKitchen() {

        String room = "Kitchen";
        Label title = sectionTitle("Kitchen");

        ToggleButton lightToggle = new ToggleButton();
        Label lightStatus = statusBadge("Off", "status-off");
        applyToggleState(lightToggle, lightStatus, false, "Light");

        lightToggle.setOnAction(e -> {
            boolean isOn = lightToggle.isSelected();
            applyToggleState(lightToggle, lightStatus, isOn, "Light");
            String result = invokeWithOfflineFallback(
                    () -> isOn ? device.turnLightOn(room) : device.turnLightOff(room),
                    "Offline: " + room + " light set to " + (isOn ? "On" : "Off")
            );
            logArea.setText(result);
        });
        Slider brightness = createSlider(0, 100, 75);
        Label brightnessValue = valueLabel(brightness, "%d%%");
        VBox lightPanel = lampControl("Light", lightToggle, lightStatus, brightness, brightnessValue);

        Slider temperature = createSlider(16, 40, 28);
        Label temperatureValue = valueLabel(temperature, "%d\u00B0C");

        Label fireStatus = statusBadge("Safe", "status-ok");

        Button checkFire = createPrimaryButton("Check Fire", () -> {
            try {
                boolean fire = device.isFireDetected();
                fireStatus.setText(fire ? "Fire Detected" : "Safe");
                setStatusClass(fireStatus, fire ? "status-danger" : "status-ok");
                logArea.setText("Kitchen fire status checked");
            } catch (Exception ignored) {}
        });

        brightness.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setBrightness(room, n.intValue()); }
            catch (Exception ignored) {}
        });
        temperature.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setTemperature(room, n.intValue()); }
            catch (Exception ignored) {}
        });

        VBox box = new VBox(10,
                title,
                labeledInput("Light", lightPanel),
                labeledInput("Temperature", row(temperature, temperatureValue)),
                labeledInput("Fire", row(fireStatus, checkFire))
        );

        registerFixedRoomControls(room, lightToggle, lightStatus, brightness, temperature, null, null, fireStatus);
        box.getStyleClass().add("card");
        box.setPrefWidth(340);
        return box;
    }

    // ================= GARAGE =================
    private VBox createGarage() {

        String room = "Garage";
        Label title = sectionTitle("Garage");

        ToggleButton lightToggle = new ToggleButton();
        Label lightStatus = statusBadge("Off", "status-off");
        applyToggleState(lightToggle, lightStatus, false, "Light");

        lightToggle.setOnAction(e -> {
            boolean isOn = lightToggle.isSelected();
            applyToggleState(lightToggle, lightStatus, isOn, "Light");
            String result = invokeWithOfflineFallback(
                    () -> isOn ? device.turnLightOn(room) : device.turnLightOff(room),
                    "Offline: " + room + " light set to " + (isOn ? "On" : "Off")
            );
            logArea.setText(result);
        });
        Slider brightness = createSlider(0, 100, 65);
        Label brightnessValue = valueLabel(brightness, "%d%%");
        brightness.valueProperty().addListener((obs, o, n) -> {
            if (syncingFromServer) {
                return;
            }
            try { device.setBrightness(room, n.intValue()); }
            catch (Exception ignored) {}
        });
        VBox lightPanel = lampControl("Light", lightToggle, lightStatus, brightness, brightnessValue);

        ToggleButton doorToggle = new ToggleButton();
        Label doorStatus = statusBadge("Unlocked", "status-warn");
        applyDoorState(doorToggle, doorStatus, false);

        doorToggle.setOnAction(e -> {
            boolean isLocked = doorToggle.isSelected();
            applyDoorState(doorToggle, doorStatus, isLocked);
            String result = invokeWithOfflineFallback(
                    () -> isLocked ? device.lockDoor(room) : device.unlockDoor(room),
                    "Offline: " + room + " door " + (isLocked ? "locked" : "unlocked")
            );
            logArea.setText(result);
        });

        VBox box = new VBox(10,
                title,
                labeledInput("Light", lightPanel),
                labeledInput("Door", toggleRow(doorToggle, doorStatus))
        );

        registerFixedRoomControls(room, lightToggle, lightStatus, brightness, null, doorToggle, doorStatus, null);
        box.getStyleClass().add("card");
        box.setPrefWidth(340);
        return box;
    }

    // ================= UTIL =================
    private Slider createSlider(int min, int max, int value) {
        Slider s = new Slider(min, max, value);
        s.setShowTickLabels(true);
        s.setShowTickMarks(true);
        return s;
    }

    private Button createPrimaryButton(String text, Runnable action) {
        Button btn = new Button(text);
        btn.getStyleClass().add("button-primary");
        btn.setOnAction(e -> action.run());
        return btn;
    }

    private Button createSecondaryButton(String text, Runnable action) {
        Button btn = new Button(text);
        btn.getStyleClass().add("button-secondary");
        btn.setOnAction(e -> action.run());
        return btn;
    }

    private Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        label.setFont(Font.font("Segoe UI", FontWeight.BOLD, 16));
        return label;
    }

    private HBox row(Node left, Node right) {
        HBox box = new HBox(10, left, right);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private HBox toggleRow(ToggleButton toggle, Label status) {
        HBox box = new HBox(10, toggle, status);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private VBox lampControl(String lampName,
                             ToggleButton lightToggle,
                             Label status,
                             Slider brightness,
                             Label brightnessValue) {

        Label lampIcon = new Label("💡");
        lampIcon.getStyleClass().add("lamp-icon");

        Label lampTitle = new Label(lampName);
        lampTitle.getStyleClass().add("lamp-title");

        Label lampMeta = brightnessValue != null ? brightnessValue : status;
        lampMeta.getStyleClass().add("lamp-meta");

        VBox lampText = new VBox(2, lampTitle, lampMeta);
        HBox header = new HBox(10, lampIcon, lampText);
        header.setAlignment(Pos.CENTER_LEFT);

        if (brightness != null) {
            header.setOnMouseClicked(e ->
                    showBrightnessDialog(lampName, brightness, lightToggle.getScene().getWindow()));
            header.getStyleClass().add("lamp-clickable");
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox tile = new HBox(10, header, spacer, lightToggle, status);
        tile.setAlignment(Pos.CENTER_LEFT);
        tile.getStyleClass().add("lamp-tile");

        return new VBox(tile);
    }
    private void showBrightnessDialog(String lampName, Slider brightness, Window owner) {
        if (brightness == null) {
            return;
        }

        Dialog<Void> dialog = new Dialog<>();
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(lampName);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Node defaultClose = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
        if (defaultClose != null) {
            defaultClose.setVisible(false);
            defaultClose.setManaged(false);
        }
        dialog.getDialogPane().getStyleClass().add("brightness-dialog-pane");

        Label title = new Label(lampName);
        title.getStyleClass().add("brightness-dialog-title");
        Button close = new Button("x");
        close.getStyleClass().add("dialog-close");
        close.setOnAction(e -> dialog.close());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox topBar = new HBox(10, close, title, spacer);
        topBar.setAlignment(Pos.CENTER_LEFT);

        Label value = new Label();
        value.textProperty().bind(Bindings.createStringBinding(
                () -> String.format("%d%%", Math.round(brightness.getValue())),
                brightness.valueProperty()
        ));
        value.getStyleClass().add("brightness-dialog-value");

        Label hint = new Label("Drag to adjust brightness");
        hint.getStyleClass().add("brightness-dialog-hint");

        StackPane dimmer = createPopupDimmer(brightness.valueProperty());
        VBox body = new VBox(12, value, hint, dimmer);
        body.setAlignment(Pos.TOP_CENTER);

        VBox wrap = new VBox(16, topBar, body);
        wrap.setPadding(new Insets(18));
        wrap.getStyleClass().add("brightness-dialog");
        dialog.getDialogPane().setContent(wrap);

        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }
        dialog.showAndWait();
    }

    private StackPane createPopupDimmer(DoubleProperty valueProperty) {
        Region shell = new Region();
        shell.getStyleClass().add("popup-dimmer-shell");

        Region lowerBody = new Region();
        lowerBody.getStyleClass().add("popup-dimmer-body");
        StackPane.setAlignment(lowerBody, Pos.BOTTOM_CENTER);
        lowerBody.setMouseTransparent(true);

        Region band = new Region();
        band.getStyleClass().add("popup-dimmer-band");
        StackPane.setAlignment(band, Pos.BOTTOM_CENTER);
        band.setMouseTransparent(true);

        StackPane dimmer = new StackPane(shell, lowerBody, band);
        dimmer.getStyleClass().add("popup-dimmer");
        dimmer.setPrefSize(190, 420);
        dimmer.setMinSize(190, 420);
        dimmer.setMaxSize(190, 420);

        Rectangle clip = new Rectangle();
        clip.setArcWidth(112);
        clip.setArcHeight(112);
        clip.widthProperty().bind(dimmer.widthProperty());
        clip.heightProperty().bind(dimmer.heightProperty());
        dimmer.setClip(clip);

        Runnable refresh = () -> {
            double ratio = Math.max(0, Math.min(1, valueProperty.get() / 100.0));
            double usable = Math.max(1, dimmer.getHeight());
            double bandHeight = 84;
            double travel = Math.max(0, usable - bandHeight);
            double lowerHeight = travel * ratio;

            lowerBody.setMinHeight(lowerHeight);
            lowerBody.setPrefHeight(lowerHeight);
            lowerBody.setMaxHeight(lowerHeight);

            band.setMinHeight(bandHeight);
            band.setPrefHeight(bandHeight);
            band.setMaxHeight(bandHeight);
            band.setTranslateY(-lowerHeight);
        };

        dimmer.heightProperty().addListener((obs, oldV, newV) -> refresh.run());
        valueProperty.addListener((obs, oldV, newV) -> refresh.run());
        refresh.run();

        dimmer.setOnMousePressed(e -> updateBrightnessFromMouse(e.getY(), dimmer.getHeight(), valueProperty));
        dimmer.setOnMouseDragged(e -> updateBrightnessFromMouse(e.getY(), dimmer.getHeight(), valueProperty));
        dimmer.setOnScroll(e -> {
            if (e.getDeltaY() == 0) {
                return;
            }
            double step = e.isControlDown() ? 5.0 : 2.0;
            double delta = e.getDeltaY() > 0 ? step : -step;
            double next = valueProperty.get() + delta;
            valueProperty.set(Math.max(0, Math.min(100, Math.round(next))));
            e.consume();
        });

        return dimmer;
    }

    private void updateBrightnessFromMouse(double mouseY, double height, DoubleProperty valueProperty) {
        double clampedY = Math.max(0, Math.min(height, mouseY));
        double ratio = 1.0 - (clampedY / Math.max(1, height));
        valueProperty.set(Math.round(ratio * 100.0));
    }

    private void showBedroomNameDialog(Label roomNameValue, Window owner) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }

        dialog.setTitle("Edit Bedroom Name");
        dialog.getDialogPane().getStyleClass().add("rename-dialog-pane");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);

        Label prompt = new Label("Bedroom Name");
        prompt.getStyleClass().add("label-muted");

        TextField input = new TextField(roomNameValue.getText());
        input.setPromptText("Type bedroom name");
        input.getStyleClass().add("rename-input");

        VBox content = new VBox(8, prompt, input);
        content.getStyleClass().add("rename-dialog");
        dialog.getDialogPane().setContent(content);

        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.disableProperty().bind(Bindings.createBooleanBinding(
                () -> input.getText() == null || input.getText().trim().isEmpty(),
                input.textProperty()
        ));

        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result == ButtonType.OK) {
            String newName = input.getText().trim();
            if (!newName.isEmpty()) {
                roomNameValue.setText(newName);
                logArea.setText("Bedroom renamed to " + newName);
            }
        }
    }

    private void showScheduleTimeDialog(Label startTimeLabel, Label endTimeLabel, Window owner, boolean openStarts) {
        int[] start = parseTime(startTimeLabel.getText(), 18, 0);
        int[] end = parseTime(endTimeLabel.getText(), 6, 0);
        final boolean[] editingStarts = {openStarts};

        Dialog<Void> dialog = new Dialog<>();
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("Schedule Time");
        dialog.getDialogPane().getStyleClass().add("schedule-dialog-pane");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Node defaultClose = dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
        if (defaultClose != null) {
            defaultClose.setVisible(false);
            defaultClose.setManaged(false);
        }

        ToggleButton startsTab = new ToggleButton("STARTS");
        startsTab.getStyleClass().add("schedule-tab");
        ToggleButton endsTab = new ToggleButton("ENDS");
        endsTab.getStyleClass().add("schedule-tab");
        ToggleGroup tabGroup = new ToggleGroup();
        startsTab.setToggleGroup(tabGroup);
        endsTab.setToggleGroup(tabGroup);
        startsTab.setSelected(openStarts);
        endsTab.setSelected(!openStarts);

        HBox tabs = new HBox(0, startsTab, endsTab);
        tabs.setAlignment(Pos.CENTER);
        tabs.getStyleClass().add("schedule-tabs");

        Label title = new Label("Select Minute Time");
        title.getStyleClass().add("schedule-picker-title");

        Label startsPreview = new Label();
        startsPreview.getStyleClass().add("schedule-preview-pill");
        Label endsPreview = new Label();
        endsPreview.getStyleClass().add("schedule-preview-pill");

        HBox previewRow = new HBox(8, startsPreview, endsPreview);
        previewRow.setAlignment(Pos.CENTER);
        previewRow.getStyleClass().add("schedule-preview-row");

        Spinner<Integer> hourSpinner = createTimeSpinner(0, 23, start[0]);
        Spinner<Integer> minuteSpinner = createTimeSpinner(0, 59, start[1]);
        HBox wheelRow = new HBox(16, hourSpinner, minuteSpinner);
        wheelRow.setAlignment(Pos.CENTER);
        wheelRow.getStyleClass().add("schedule-wheel-row");

        Runnable refreshPreview = () -> {
            startsPreview.setText("STARTS " + formatTime(start[0], start[1]));
            endsPreview.setText("ENDS " + formatTime(end[0], end[1]));
            startsPreview.getStyleClass().remove("schedule-preview-active");
            endsPreview.getStyleClass().remove("schedule-preview-active");
            if (editingStarts[0]) {
                startsPreview.getStyleClass().add("schedule-preview-active");
            } else {
                endsPreview.getStyleClass().add("schedule-preview-active");
            }
        };

        Runnable saveCurrent = () -> {
            if (editingStarts[0]) {
                start[0] = hourSpinner.getValue();
                start[1] = minuteSpinner.getValue();
            } else {
                end[0] = hourSpinner.getValue();
                end[1] = minuteSpinner.getValue();
            }
            refreshPreview.run();
        };

        Runnable loadCurrent = () -> {
            int hour = editingStarts[0] ? start[0] : end[0];
            int minute = editingStarts[0] ? start[1] : end[1];
            hourSpinner.getValueFactory().setValue(hour);
            minuteSpinner.getValueFactory().setValue(minute);
        };

        hourSpinner.valueProperty().addListener((obs, oldV, newV) -> saveCurrent.run());
        minuteSpinner.valueProperty().addListener((obs, oldV, newV) -> saveCurrent.run());

        startsTab.setOnAction(e -> {
            saveCurrent.run();
            editingStarts[0] = true;
            loadCurrent.run();
            refreshPreview.run();
        });
        endsTab.setOnAction(e -> {
            saveCurrent.run();
            editingStarts[0] = false;
            loadCurrent.run();
            refreshPreview.run();
        });

        Button doneButton = new Button("DONE");
        doneButton.getStyleClass().add("schedule-done-button");
        doneButton.setOnAction(e -> {
            saveCurrent.run();
            startTimeLabel.setText(formatTime(start[0], start[1]));
            endTimeLabel.setText(formatTime(end[0], end[1]));
            dialog.close();
        });

        VBox content = new VBox(14, tabs, title, previewRow, wheelRow, doneButton);
        content.getStyleClass().add("schedule-dialog");
        content.setAlignment(Pos.TOP_CENTER);
        content.setPadding(new Insets(14, 14, 18, 14));
        dialog.getDialogPane().setContent(content);

        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        refreshPreview.run();
        dialog.showAndWait();
    }

    private Spinner<Integer> createTimeSpinner(int min, int max, int value) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, value);
        factory.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer number) {
                return number == null ? "00" : String.format("%02d", number);
            }

            @Override
            public Integer fromString(String text) {
                try {
                    return Math.max(min, Math.min(max, Integer.parseInt(text.trim())));
                } catch (Exception ignored) {
                    return value;
                }
            }
        });

        Spinner<Integer> spinner = new Spinner<>(factory);
        spinner.setEditable(true);
        spinner.getStyleClass().add("schedule-spinner");
        spinner.setPrefWidth(120);
        spinner.setMinWidth(120);
        spinner.getEditor().setOnAction(e -> commitSpinnerEditor(spinner, min, max));
        spinner.focusedProperty().addListener((obs, oldV, focused) -> {
            if (!focused) {
                commitSpinnerEditor(spinner, min, max);
            }
        });
        spinner.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() > 0) {
                spinner.increment();
                e.consume();
            } else if (e.getDeltaY() < 0) {
                spinner.decrement();
                e.consume();
            }
        });
        return spinner;
    }

    private void commitSpinnerEditor(Spinner<Integer> spinner, int min, int max) {
        SpinnerValueFactory<Integer> factory = spinner.getValueFactory();
        if (factory == null) {
            return;
        }
        String text = spinner.getEditor().getText();
        try {
            int parsed = Integer.parseInt(text.trim());
            int clamped = Math.max(min, Math.min(max, parsed));
            factory.setValue(clamped);
        } catch (Exception ignored) {
            Integer current = factory.getValue();
            spinner.getEditor().setText(String.format("%02d", current == null ? 0 : current));
        }
    }

    private int[] parseTime(String time, int defaultHour, int defaultMinute) {
        if (time == null) {
            return new int[]{defaultHour, defaultMinute};
        }
        String[] parts = time.trim().split(":");
        if (parts.length != 2) {
            return new int[]{defaultHour, defaultMinute};
        }
        try {
            int hour = Math.max(0, Math.min(23, Integer.parseInt(parts[0].trim())));
            int minute = Math.max(0, Math.min(59, Integer.parseInt(parts[1].trim())));
            return new int[]{hour, minute};
        } catch (Exception ignored) {
            return new int[]{defaultHour, defaultMinute};
        }
    }

    private String formatTime(int hour, int minute) {
        return String.format("%02d:%02d", hour, minute);
    }

    private VBox labeledInput(String label, Node input) {
        Label lbl = new Label(label);
        lbl.getStyleClass().add("label-muted");
        return new VBox(6, lbl, input);
    }

    private Label valueLabel(Slider slider, String format) {
        Label lbl = new Label();
        lbl.getStyleClass().add("value-label");
        lbl.textProperty().bind(Bindings.createStringBinding(
                () -> String.format(format, Math.round(slider.getValue())),
                slider.valueProperty()
        ));
        return lbl;
    }

    private void applyToggleState(ToggleButton toggle, Label status, boolean on, String label) {
        toggle.setSelected(on);
        toggle.setText(on ? "Light On" : "Light Off");
        toggle.getStyleClass().removeAll("toggle-on", "toggle-off");
        toggle.getStyleClass().add(on ? "toggle-on" : "toggle-off");
        status.setText(on ? "On" : "Off");
        setStatusClass(status, on ? "status-ok" : "status-off");
    }

    private void applyDoorState(ToggleButton toggle, Label status, boolean locked) {
        toggle.setSelected(locked);
        toggle.setText(locked ? "Door Locked" : "Door Unlocked");
        toggle.getStyleClass().removeAll("toggle-on", "toggle-off");
        toggle.getStyleClass().add(locked ? "toggle-on" : "toggle-off");
        status.setText(locked ? "Locked" : "Unlocked");
        setStatusClass(status, locked ? "status-danger" : "status-warn");
    }

    private Label statusBadge(String text, String styleClass) {
        Label badge = new Label(text);
        badge.getStyleClass().addAll("status-pill", styleClass);
        return badge;
    }

    private void setStatusClass(Label badge, String styleClass) {
        badge.getStyleClass().removeAll("status-ok", "status-off", "status-danger", "status-warn");
        badge.getStyleClass().add(styleClass);
    }

    @FunctionalInterface
    private interface DeviceCall {
        String run() throws Exception;
    }

    private String invokeWithOfflineFallback(DeviceCall action, String fallbackMessage) {
        if (device == null) {
            return fallbackMessage;
        }
        try {
            return action.run();
        } catch (Exception ex) {
            return fallbackMessage;
        }
    }

    private void refreshRoom(String roomOrMessage) {
        if (logArea == null) {
            return;
        }

        String value = roomOrMessage == null ? "" : roomOrMessage.trim();
        if (value.isEmpty()) {
            logArea.setText("Update received");
            return;
        }

        String status = invokeWithOfflineFallback(
                () -> device.getRoomStatus(value),
                "Update received: " + value
        );
        logArea.setText(status);
        applySnapshotFromStatus(status);
    }

    private void registerBedroomControls(String roomId,
                                         ToggleButton lightToggle,
                                         Label lightStatus,
                                         Slider brightness,
                                         Slider temperature,
                                         ToggleButton doorToggle,
                                         Label doorStatus) {
        BedroomControls controls = new BedroomControls();
        controls.roomId = roomId;
        controls.lightToggle = lightToggle;
        controls.lightStatus = lightStatus;
        controls.brightness = brightness;
        controls.temperature = temperature;
        controls.doorToggle = doorToggle;
        controls.doorStatus = doorStatus;
        bedroomControls.add(controls);
    }

    private void registerFixedRoomControls(String room,
                                           ToggleButton lightToggle,
                                           Label lightStatus,
                                           Slider brightness,
                                           Slider temperature,
                                           ToggleButton doorToggle,
                                           Label doorStatus,
                                           Label fireStatus) {
        RoomControls controls = new RoomControls();
        controls.lightToggle = lightToggle;
        controls.lightStatus = lightStatus;
        controls.brightness = brightness;
        controls.temperature = temperature;
        controls.doorToggle = doorToggle;
        controls.doorStatus = doorStatus;
        controls.fireStatus = fireStatus;
        fixedRoomControls.put(room, controls);
    }

    private void applySnapshotFromStatus(String status) {
        RoomSnapshot snapshot = parseRoomStatus(status);
        if (snapshot == null || snapshot.room == null || snapshot.room.isEmpty()) {
            return;
        }
        applySnapshotToRoom(snapshot);
    }

    private RoomSnapshot parseRoomStatus(String status) {
        if (status == null || !status.contains("Room:")) {
            return null;
        }

        RoomSnapshot snapshot = new RoomSnapshot();
        String[] lines = status.split("\\R");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.startsWith("Room:")) {
                snapshot.room = line.substring("Room:".length()).trim();
            } else if (line.startsWith("Light:")) {
                String light = line.substring("Light:".length()).trim();
                if (light.equalsIgnoreCase("ON")) {
                    snapshot.lightOn = true;
                } else if (light.equalsIgnoreCase("OFF")) {
                    snapshot.lightOn = false;
                }
            } else if (line.startsWith("Brightness:")) {
                snapshot.brightness = firstInteger(line);
            } else if (line.startsWith("Temperature:")) {
                snapshot.temperature = firstInteger(line);
            } else if (line.startsWith("Door:")) {
                String door = line.substring("Door:".length()).trim();
                if (door.equalsIgnoreCase("Locked")) {
                    snapshot.doorLocked = true;
                } else if (door.equalsIgnoreCase("Unlocked")) {
                    snapshot.doorLocked = false;
                }
            } else if (line.startsWith("Fire:")) {
                String fire = line.substring("Fire:".length()).trim().toUpperCase();
                if (fire.contains("YES")) {
                    snapshot.fireDetected = true;
                } else if (fire.contains("SAFE")) {
                    snapshot.fireDetected = false;
                }
            }
        }

        return snapshot;
    }

    private Integer firstInteger(String text) {
        if (text == null) {
            return null;
        }
        int start = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isDigit(c)) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return null;
        }
        int end = start;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        try {
            return Integer.parseInt(text.substring(start, end));
        } catch (Exception ignored) {
            return null;
        }
    }

    private void applySnapshotToRoom(RoomSnapshot snapshot) {
        RoomControls controls = fixedRoomControls.get(snapshot.room);
        if (controls == null) {
            for (BedroomControls bedroom : bedroomControls) {
                String bedroomRoomId = bedroom.roomId == null ? "" : bedroom.roomId.trim();
                if (bedroomRoomId.equalsIgnoreCase(snapshot.room)) {
                    controls = bedroom;
                    break;
                }
            }
        }

        if (controls == null) {
            return;
        }

        RoomControls target = controls;
        runServerSync(() -> {
            if (snapshot.lightOn != null && target.lightToggle != null && target.lightStatus != null) {
                applyToggleState(target.lightToggle, target.lightStatus, snapshot.lightOn, "Light");
            }
            if (snapshot.brightness != null && target.brightness != null) {
                target.brightness.setValue(snapshot.brightness);
            }
            if (snapshot.temperature != null && target.temperature != null) {
                target.temperature.setValue(snapshot.temperature);
            }
            if (snapshot.doorLocked != null && target.doorToggle != null && target.doorStatus != null) {
                applyDoorState(target.doorToggle, target.doorStatus, snapshot.doorLocked);
            }
            if (snapshot.fireDetected != null && target.fireStatus != null) {
                target.fireStatus.setText(snapshot.fireDetected ? "Fire Detected" : "Safe");
                setStatusClass(target.fireStatus, snapshot.fireDetected ? "status-danger" : "status-ok");
            }
        });
    }

    private void runServerSync(Runnable action) {
        boolean previous = syncingFromServer;
        syncingFromServer = true;
        try {
            action.run();
        } finally {
            syncingFromServer = previous;
        }
    }

    private void registerForCallbacks() {
        if (device == null || callbackRegistered) {
            return;
        }
        try {
            callbackStub = (ClientCallback) UnicastRemoteObject.exportObject(this, 0);
            device.registerClient(callbackStub);
            callbackRegistered = true;
        } catch (Exception ex) {
            callbackRegistered = false;
            callbackStub = null;
            if (logArea != null) {
                logArea.setText("Connected without callback updates");
            }
        }
    }

    private void unregisterFromCallbacks() {
        if (callbackRegistered && device != null && callbackStub != null) {
            try {
                device.unregisterClient(callbackStub);
            } catch (Exception ignored) {
            }
        }
        try {
            UnicastRemoteObject.unexportObject(this, true);
        } catch (NoSuchObjectException ignored) {
        }
        callbackRegistered = false;
        callbackStub = null;
    }

    private void showError(String msg) {
        Alert alert = new Alert(Alert.AlertType.ERROR, msg, ButtonType.OK);
        alert.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void stop() {
        unregisterFromCallbacks();
    }


    @Override
    public void notifyUpdate(String room) {
        Platform.runLater(() -> {
            refreshRoom(room);
        });
    }
}
