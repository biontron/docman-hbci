package hbci4java.existdb;

import java.io.IOException;
import java.io.Console;

public class ConsoleMessageHandler extends MessageHandler {

	public  ConsoleMessageHandler() {
	}

	public String readMessage() {
		// Niemals blockierend lesen: auf dem eXist-Server haengt readLine() sonst endlos
		// ("Prüfe…" in der UI). Interaktive SCA braucht HttpMessageHandler + MessageIn/Out.
		throw new IllegalStateException(
				"SCA/TAN benoetigt MessageIn/MessageOut-URLs (ConsoleMessageHandler ist nicht interaktiv).");
	}

    public void sendMessage(String message) {
		System.out.println(message);
    }
}