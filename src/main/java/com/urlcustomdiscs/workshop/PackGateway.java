package com.urlcustomdiscs.workshop;

import java.io.IOException;
import org.bukkit.entity.Player;

/** Small boundary for the external plugin; in-memory tests need no server or network sockets. */
interface PackGateway {
    boolean ready();
    void send(Player player) throws ReflectiveOperationException;
    PackFiles.Snapshot cached(String hash);
    PackFiles.Snapshot snapshot(String expectedHash) throws IOException;
}
