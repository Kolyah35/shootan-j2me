import enet.ENetClient;
import enet.ENetEvent;
import enet.ENetPacket;
import enet.midp.DatagramTransport;

import javax.microedition.lcdui.game.Sprite;
import java.io.*;
import java.util.Vector;

public class Multiplayer {
    static public final int STATE_DISCONNECTED = 0;
    static public final int STATE_CONNECTING = 1;
    static public final int STATE_LOGGING_IN = 2;
    static public final int STATE_CONNECTED = 3;

    static final int PACKET_AUTH = 0;
    static final int PACKET_ADDPLAYER = 1;
    static final int PACKET_MOVE = 2;
    static final int PACKET_REMOVEPLAYER = 3;
    static final int PACKET_ADDBULLET = 4;
    static final int PACKET_REMOVEBULLET = 5;
    static final int PACKET_SETHP = 6;
    static final int PACKET_ADDWEAPON = 7;
    static final int PACKET_UPDATEWEAPON = 8;
    static final int PACKET_LEVEL = 9;
    static final int PACKET_UPDATECOLLECTIBLE = 10;
    static final int PACKET_SETSCORE = 11;
    static final int PACKET_UPDATEANGLE = 12;
    static final int PACKET_MESSAGE = 13;
    static final int PACKET_DAMAGE = 14;
    static final int PACKET_ROUNDEND = 15;
    static final int PACKET_THROWGRENADE = 16;
    static final int PACKET_ADDGRENADE = 17;
    static final int PACKET_REMOVEGRENADE = 18;
    static final int PACKET_REVIVE = 19;
    static final int PACKET_ADDALLPLAYERS = 20;
    static final int PACKET_SHOOT = 21;
    static final int PACKET_ADDGRENADEINVENTORY = 22;

    private static final int NAME_FIELD_SIZE = 32;
    private static final int MAX_NAME_BYTES = 30;
    private static final int MESSAGE_FIELD_SIZE = 512;
    // "<nickname> " + NULL
    private static final int MAX_MESSAGE_BYTES = MESSAGE_FIELD_SIZE - 1 - MAX_NAME_BYTES - 3;

    public String host;
    public int port = 6890;

    private final ENetClient client;
    public int state = STATE_DISCONNECTED;
    public Vector remotePlayers = new Vector();

    private final Game game;

    public Multiplayer(Game game, String host) throws IOException {
        this.game = game;
        { // make url and port
            int idx = host.indexOf(":");

            if (idx > 0) {
                this.port = Integer.parseInt(host.substring(idx + 1));
                this.host = host.substring(0, idx);
            } else {
                this.host = host;
            }
        }

        this.client = new ENetClient(new DatagramTransport(this.host, this.port));
    }

    public void connect() {
        byte[] loginPacket;
        try {
            byte[] name = game.player.username.getBytes("UTF-8");
            if (name.length == 0 || name.length > MAX_NAME_BYTES || game.player.username.indexOf('\0') >= 0) {
                game.disconnectedServer("Nickname must be 1-30 UTF-8 bytes.");
                return;
            }
            // header, char username[32], uint8_t hat.
            loginPacket = new byte[1 + NAME_FIELD_SIZE + 1];
            loginPacket[0] = PACKET_AUTH;
            System.arraycopy(name, 0, loginPacket, 1, name.length);
            loginPacket[1 + NAME_FIELD_SIZE] = game.player.hat;
        } catch (IOException exception) {
            game.disconnectedServer(exception.toString());
            return;
        }

        System.out.println("Connecting to " + this.host + ":" + this.port + "...");
        client.connect(2, 0);

        state = STATE_CONNECTING;

        // wait for connection 15 sec
        ENetEvent e = client.service(15000);
        if (e == null || e.type != ENetEvent.CONNECT) {
            state = STATE_DISCONNECTED;
            game.disconnectedServer("Could not connect to " + host + ":" + port);
            return;
        }

        state = STATE_LOGGING_IN;

        client.send(0, loginPacket, ENetPacket.FLAG_RELIABLE);
    }

    public void update() {
        // process 64 packets at once
        for (int j = 0; j < 64; j++) {
            ENetEvent e = client.service(0);
            if (e == null) break;

            if (e.type == ENetEvent.RECEIVE) handlePacket(e.packet);
            if (e.type == ENetEvent.DISCONNECT) game.disconnectedServer("Disconnected from server.");
        }
    }

    public void close() {
        client.disconnect(0);
    }

    private final byte[] movePacket = new byte[13];
    public void sendMove(Game.Player player) {
        movePacket[0] = PACKET_MOVE;

        Utils.writeFloatLE(movePacket, 5, player.x);
        Utils.writeFloatLE(movePacket, 9, player.y);

        client.send(0, movePacket, 0);
    }

    private final byte[] anglePacket = new byte[9];

    /**
     * @param angle in degrees
     */
    public void sendAngle(float angle) {
        anglePacket[0] = PACKET_UPDATEANGLE;
        Utils.writeFloatLE(anglePacket, 5, angle);

        client.send(0, anglePacket, 0);
    }

    private final byte[] universalPacket = new byte[5];

    /**
     * @param bulletAngle in radians
     */
    public void sendShoot(float bulletAngle) {
        universalPacket[0] = PACKET_SHOOT;
        Utils.writeFloatLE(universalPacket, 1, (float) bulletAngle);

        client.send(0, universalPacket, ENetPacket.FLAG_RELIABLE);
    }

    /**
     * @param grenadeAngle in radians
     */
    public void sendThrowGrenade(float grenadeAngle) {
        universalPacket[0] = PACKET_THROWGRENADE;
        Utils.writeFloatLE(universalPacket, 1, (float) grenadeAngle);

        client.send(0, universalPacket, ENetPacket.FLAG_RELIABLE);
    }

    private final byte[] changeWeaponPacket = new byte[6];
    public void sendChangeWeapon(byte weapon) {
        changeWeaponPacket[0] = PACKET_UPDATEWEAPON;
        changeWeaponPacket[5] = weapon;

        client.send(0, changeWeaponPacket, ENetPacket.FLAG_RELIABLE);
    }

    private final byte[] revivePacket = new byte[13];
    public void sendRevive() {
        revivePacket[0] = PACKET_REVIVE;

        client.send(0, revivePacket, ENetPacket.FLAG_RELIABLE);
    }

    public void sendChatMessage(String message) throws IOException {
        byte[] text = message.getBytes("UTF-8");
        if (text.length > MAX_MESSAGE_BYTES || message.indexOf('\0') >= 0) {
            throw new IOException("Invalid chat message (maximum " + MAX_MESSAGE_BYTES + " UTF-8 bytes)");
        }

        byte[] chatPacket = new byte[1 + MESSAGE_FIELD_SIZE];
        chatPacket[0] = PACKET_MESSAGE;
        System.arraycopy(text, 0, chatPacket, 1, text.length);
        client.send(0, chatPacket, ENetPacket.FLAG_RELIABLE);
    }

    private void handlePacket(ENetPacket packet)  {
        ByteArrayInputStream bytes = new ByteArrayInputStream(packet.data);
        DataInputStream in = new DataInputStream(bytes);

        int header = -1;

        try {
            header = in.readByte();

            switch (header) {
                case PACKET_ADDALLPLAYERS: {
                    System.out.println("Collecting players...");
                    int count = in.readUnsignedByte();

                    for (int i = 0; i < count; i++) {
                        int id = Utils.readIntLE(in);
                        float x = Utils.readFloatLE(in);
                        float y = Utils.readFloatLE(in);

                        int nameLen = Utils.readShortLE(in);
                        if (nameLen > NAME_FIELD_SIZE - 1 || nameLen + 4 > in.available()) {
                            throw new IOException("Invalid roster nickname length");
                        }
                        byte[] name = new byte[nameLen];
                        in.readFully(name);

                        byte hp = in.readByte();
                        byte weapon = in.readByte();
                        byte hat = in.readByte();
                        boolean isDied = in.readBoolean();

                        addRemotePlayer(new RemotePlayer(
                                id, new String(name, "UTF-8"),
                                (int) (x * 8.f),
                                (int) (y * 8.f),
                                hp, hat, weapon, isDied
                        ));
                    }

                    break;
                }

                case PACKET_ADDPLAYER: {
                    int id = Utils.readIntLE(in);
                    float x = Utils.readFloatLE(in);
                    float y = Utils.readFloatLE(in);
                    byte hat = in.readByte();

                    System.out.println("x=" + x + "; y=" + y + "; id=" + id + "; hat=" + hat);

                    byte[] name = new byte[NAME_FIELD_SIZE];
                    in.readFully(name);

                    int nameLen = 0;
                    while (nameLen < name.length && name[nameLen] != 0) nameLen++;
                    String nameStr = new String(name, 0, nameLen, "UTF-8");

                    if (game.player.username.equals(nameStr)) {
                        game.player.id = id;
                        game.player.x = x;
                        game.player.y = y;
                    } else {
                        addRemotePlayer(new RemotePlayer(
                                id, nameStr,
                                (int) (x * 8.f),
                                (int) (y * 8.f),
                                (byte) 100, hat, (byte) 0, false
                        ));
                    }
                    break;
                }

                case PACKET_MOVE: {
                    int id = Utils.readIntLE(in);
                    float x = Utils.readFloatLE(in);
                    float y = Utils.readFloatLE(in);

                    if (id != game.player.id) {
                        RemotePlayer remotePlayer = getRemotePlayer(id);

                        if (remotePlayer != null) {
                            remotePlayer.x = (int) (x * 8.f);
                            remotePlayer.y = (int) (y * 8.f);
                        }
                    } else {
                        game.player.x = x;
                        game.player.y = y;
                    }

                    break;
                }

                case PACKET_REMOVEPLAYER: {
                    removeRemotePlayer(Utils.readIntLE(in));
                    break;
                }

                case PACKET_LEVEL: {
                    // packet level is considered to be accepted and connected and ready to play
                    game.connectedServer(Level.createFromPacket(in));
                    state = STATE_CONNECTED;
                    break;
                }

                case PACKET_SETHP: {
                    int id = Utils.readIntLE(in);
                    int hp = Utils.readIntLE(in);

                    if (id != game.player.id) {
                        RemotePlayer remotePlayer = getRemotePlayer(id);

                        if (remotePlayer != null) {
                            remotePlayer.hp = hp;
                        }
                    } else {
                        game.player.hp = hp;
                    }

                    break;
                }

                case PACKET_UPDATEANGLE: {
                    int id = Utils.readIntLE(in);

                    if (id != game.player.id) {
                        float angle = Utils.readFloatLE(in);
                        RemotePlayer remotePlayer = getRemotePlayer(id);

                        if (remotePlayer != null) {
                            remotePlayer.transform = Math.cos(Math.toRadians(angle)) < 0 ? Sprite.TRANS_MIRROR : Sprite.TRANS_NONE;
                        }
                    }

                    break;
                }

                case PACKET_ADDBULLET: {
                    Game.Bullet bullet = new Game.Bullet();
                    Utils.readFloatLE(in); // unused angle field
                    bullet.id = Utils.readIntLE(in);
                    bullet.x = Utils.readFloatLE(in);
                    bullet.y = Utils.readFloatLE(in);
                    bullet.speedX = Utils.readFloatLE(in);
                    bullet.speedY = Utils.readFloatLE(in);

                    game.addBullet(bullet);
                    break;
                }

                case PACKET_REMOVEBULLET: {
                    int id = Utils.readIntLE(in);
                    game.removeBullet(id);
                    break;
                }

                case PACKET_UPDATEWEAPON: {
                    int id = Utils.readIntLE(in);
                    byte weapon = in.readByte();
                    if (weapon < 0 || weapon >= game.player.weapons.length) break;

                    if (id == game.player.id) {
                        game.player.weapon = weapon;
                    } else {
                        RemotePlayer remote = getRemotePlayer(id);

                        if (remote != null) remote.weapon = weapon;
                    }

                    break;
                }

                case PACKET_ADDWEAPON: {
                    byte weapon = in.readByte();
                    if (weapon >= 0 && weapon < game.player.weapons.length) {
                        game.player.weapons[weapon] = true;
                    }
                    break;
                }

                case PACKET_SETSCORE: {
                    int id = Utils.readIntLE(in);
                    int killedId = Utils.readIntLE(in);
                    int score = Utils.readIntLE(in);

                    if (killedId != game.player.id) {
                        RemotePlayer remotePlayer = getRemotePlayer(killedId);

                        if (remotePlayer != null) {
                            remotePlayer.isDied = true;
                        }
                    } else {
                        game.player.isDied = true;
                    }

                    if (id != game.player.id) {
                        RemotePlayer remotePlayer = getRemotePlayer(id);

                        if (remotePlayer != null) {
                            remotePlayer.score = score;
                        }
                    } else {
                        game.player.score = score;
                    }

                    break;
                }

                case PACKET_MESSAGE: {
                    int length = 0;
                    int limit = Math.min(MESSAGE_FIELD_SIZE, packet.data.length - 1);
                    while (length < limit && packet.data[1 + length] != 0) length++;

                    if (length > 0) {
                        String message = new String(packet.data, 1, length, "UTF-8");
                        game.addChatMessage(message);
                    }

                    break;
                }
                // TODO: damage packet

                case PACKET_ROUNDEND: {
                    int winnerId = Utils.readIntLE(in);
                    if (winnerId != 0)
                        game.roundEnd(winnerId);
                    else
                        game.roundBegin();
                    break;
                }

                case PACKET_UPDATECOLLECTIBLE: {
                    float x = Utils.readFloatLE(in);
                    float y = Utils.readFloatLE(in);
                    byte type = in.readByte();

                    Level.Collectible coll = game.lvl.findNearestCollectible(x, y);

                    if (coll != null) {
                        coll.type = type;
                    }
                    break;
                }

                case PACKET_ADDGRENADE: {
                    Game.Grenade grenade = new Game.Grenade();

                    // AddGrenadePacket has the same layout as AddBulletPacket lul
                    Utils.readFloatLE(in);
                    grenade.id = Utils.readIntLE(in);
                    grenade.x = Utils.readFloatLE(in);
                    grenade.y = Utils.readFloatLE(in);
                    grenade.speedX = Utils.readFloatLE(in);
                    grenade.speedY = Utils.readFloatLE(in);

                    game.addGrenade(grenade);
                    break;
                }

                case PACKET_ADDGRENADEINVENTORY: {
                    game.player.grenade = in.readUnsignedByte() != 0;
                    break;
                }

                case PACKET_REMOVEGRENADE: {
                    game.removeGrenade(Utils.readIntLE(in));
                    break;
                }

                case PACKET_REVIVE: {
                    int id = Utils.readIntLE(in);
                    float x = Utils.readFloatLE(in);
                    float y = Utils.readFloatLE(in);

                    if (id != game.player.id) {
                        RemotePlayer remotePlayer = getRemotePlayer(id);

                        if (remotePlayer != null) {
                            remotePlayer.x = (int)(x * 8);
                            remotePlayer.y = (int)(y * 8);
                            remotePlayer.isDied = false;
                            remotePlayer.hp = 100;
                        }
                    } else {
                        game.player.x = x;
                        game.player.y = y;
                        game.player.hp = 100;
                        game.player.isDied = false;
                    }

                    break;
                }
            }
        } catch (IOException e) {
            System.out.println(
                    "Packet read error: type=" + header +
                    " size=" + packet.data.length +
                    " offset=" + (packet.data.length - bytes.available()) +
                    " remaining=" + bytes.available() +
                    " exception=" + e.toString()
            );
            e.printStackTrace();
        }
    }

    private void addRemotePlayer(RemotePlayer player) {
        for (int i = 0; i < remotePlayers.size(); i++) {
            RemotePlayer remotePlayer = (RemotePlayer) remotePlayers.elementAt(i);

            if (remotePlayer.id == player.id) {
                remotePlayers.setElementAt(player, i);
                return;
            }
        }

        remotePlayers.addElement(player);
    }

    private void removeRemotePlayer(int id) {
        for (int i = 0; i < remotePlayers.size(); i++) {
            RemotePlayer remotePlayer = (RemotePlayer)remotePlayers.elementAt(i);
            if (remotePlayer.id == id) {
                remotePlayers.removeElementAt(i);
                return;
            }
        }
    }

    private RemotePlayer getRemotePlayer(int id) {
        for (int i = 0; i < remotePlayers.size(); i++) {
            RemotePlayer remotePlayer = (RemotePlayer)remotePlayers.elementAt(i);
            if (remotePlayer.id == id) return remotePlayer;
        }

        return null;
    }
}