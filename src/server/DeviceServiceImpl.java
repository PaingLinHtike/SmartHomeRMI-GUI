package server;

import common.ClientCallback;
import common.DeviceService;
import model.Room;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;


public class DeviceServiceImpl extends UnicastRemoteObject implements DeviceService {

    private Map<String, Room> rooms = new HashMap<>();
    private int totalEnergy = 0;

    // ⭐ callback clients list
    private final List<ClientCallback> clients = new CopyOnWriteArrayList<>();

    // Schedule map
    private Map<String, List<String>> lightSchedule = new HashMap<>();

    protected DeviceServiceImpl() throws RemoteException {
        super();

        rooms.put("Luke's Room", new Room("Luke's Room"));
        rooms.put("Alice's Room", new Room("Alice's Room"));
        rooms.put("Bob's Room", new Room("Bob's Room"));
        rooms.put("LivingRoom", new Room("LivingRoom"));
        rooms.put("Kitchen", new Room("Kitchen"));
        rooms.put("Garage", new Room("Garage"));

        startKitchenFireSimulation();
    }

    // ================= CALLBACK MANAGEMENT =================

    public void registerClient(ClientCallback client) throws RemoteException {
        if (client == null) {
            return;
        }
        if (!clients.contains(client)) {
            clients.add(client);
        }
        System.out.println("Client registered. Total: " + clients.size());
    }

    public void unregisterClient(ClientCallback client) throws RemoteException {
        if (client != null) {
            clients.remove(client);
        }
        System.out.println("Client removed. Total: " + clients.size());
    }

    private void notifyAllClients(String room) {
        for (ClientCallback c : clients) {
            try {
                c.notifyUpdate(room);
            } catch (Exception e) {
                clients.remove(c);
            }
        }
    }

    // ================= ENERGY =================

    private synchronized void addEnergyUsage(int amount) {
        totalEnergy += amount;
    }

    public int getTotalEnergy() throws RemoteException {
        return totalEnergy;
    }

    // ================= LIGHT =================

    public String turnLightOn(String room) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setLightOn(true);
        addEnergyUsage(5);

        notifyAllClients(room); // ⭐ IMPORTANT

        return room + " light turned ON";
    }

    public String turnLightOff(String room) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setLightOn(false);

        notifyAllClients(room);

        return room + " light turned OFF";
    }

    public String setBrightness(String room, int value) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setBrightness(value);
        addEnergyUsage(value / 10);

        notifyAllClients(room);

        return room + " brightness set to " + value + "%";
    }

    public String setLightMode(String room, String mode) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        if (mode.equalsIgnoreCase("SLEEP")) {
            r.setBrightness(20);
            r.setTemperature(22);
            addEnergyUsage(5);

            notifyAllClients(room);

            return room + " Sleep Mode activated";
        }
        return "Mode not supported";
    }

    // ================= TEMPERATURE =================

    public String setTemperature(String room, int value) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setTemperature(value);
        addEnergyUsage(3);

        notifyAllClients(room);

        return room + " temperature set to " + value + "°C";
    }

    // ================= DOOR =================

    public String lockDoor(String room) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setLocked(true);

        notifyAllClients(room);

        return room + " door locked";
    }

    public String unlockDoor(String room) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        r.setLocked(false);

        notifyAllClients(room);

        return room + " door unlocked";
    }

    // ================= LIVING ROOM =================

    public String activateLivingMode(String mode) throws RemoteException {
        Room r = rooms.get("LivingRoom");
        if (r == null) return "Living Room not found";

        switch (mode.toUpperCase()) {
            case "MOVE":
                r.setBrightness(75);
                r.setTemperature(24);
                break;
            case "PARTY":
                r.setBrightness(100);
                r.setTemperature(20);
                break;
            case "RELAX":
                r.setBrightness(40);
                r.setTemperature(23);
                break;
        }

        addEnergyUsage(10);
        notifyAllClients("LivingRoom");

        return "Living Room " + mode + " mode activated";
    }

    public String openCurtain() throws RemoteException {
        Room r = rooms.get("LivingRoom");
        if (r == null) return "Living Room not found";

        r.setCurtainOpen(true);
        notifyAllClients("LivingRoom");

        return "Living Room curtain opened";
    }

    public String closeCurtain() throws RemoteException {
        Room r = rooms.get("LivingRoom");
        if (r == null) return "Living Room not found";

        r.setCurtainOpen(false);
        notifyAllClients("LivingRoom");

        return "Living Room curtain closed";
    }

    // ================= FIRE =================

    public boolean isFireDetected() throws RemoteException {
        return rooms.get("Kitchen").isFireDetected();
    }

    private void startKitchenFireSimulation() {
        new Thread(() -> {
            Random random = new Random();
            while (true) {
                try {
                    Thread.sleep(10000);
                    if (random.nextInt(10) == 5) {
                        rooms.get("Kitchen").setFireDetected(true);
                        notifyAllClients("Kitchen");
                        System.out.println("🔥 FIRE DETECTED IN KITCHEN!");
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }).start();
    }

    // ================= STATUS =================

    public String getRoomStatus(String room) throws RemoteException {
        Room r = rooms.get(room);
        if (r == null) return "Room not found";

        return "Room: " + room +
                "\nLight: " + (r.isLightOn() ? "ON" : "OFF") +
                "\nBrightness: " + r.getBrightness() + "%" +
                "\nTemperature: " + r.getTemperature() + "°C" +
                "\nDoor: " + (r.isLocked() ? "Locked" : "Unlocked") +
                "\nCurtain: " + (r.isCurtainOpen() ? "Open" : "Closed") +
                "\nFire: " + (r.isFireDetected() ? "🔥 YES" : "Safe") +
                "\nTotal Energy Used: " + totalEnergy + " units";
    }

    // ================= SCHEDULE =================

    public String scheduleLight(String room, String fromTime, String toTime, boolean turnOn) throws RemoteException {
        lightSchedule.put(room, Arrays.asList(fromTime, toTime, turnOn ? "ON" : "OFF"));
        notifyAllClients(room);
        return "Light schedule set for " + room;
    }
}
