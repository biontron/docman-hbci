public class Test {

	public static void main(String[] args) {
		String user = System.getenv("DOCMAN_HBCI_USER");
		String pass = System.getenv("DOCMAN_HBCI_PASSWORD");
		if (user == null || user.isEmpty() || pass == null || pass.isEmpty()) {
			System.err.println("DOCMAN_HBCI_USER und DOCMAN_HBCI_PASSWORD setzen. Kontodaten stehen nicht in dieser Datei.");
			return;
		}
		System.out.println("Zugangsdaten sind gesetzt. Kontodaten stehen nicht in dieser Datei.");
	}
}
