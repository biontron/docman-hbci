package hbci4java.existdb;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.locks.ReentrantLock;
import java.io.Console;
import java.util.Date;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.HashMap;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRKUms.UmsLine;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.callback.AbstractHBCICallback;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.manager.BankInfo;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Value;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.math.BigInteger;
import java.util.Base64;
import java.util.Calendar;
import java.nio.charset.StandardCharsets;

/*
Liste aller GV https://github.com/willuhn/hbci4java/tree/master/src/org/kapott/hbci/GV 
*/


/**
 * Demo zum Abruf von Umsaetzen per PIN/TAN-Verfahren.
 * 
 * Die folgende Demo zeigt mit dem minimal noetigen Code, wie eine
 * Umsatz-Abfrage fuer ein Konto durchgefuehrt werden kann. Hierzu wird der
 * Einfachheit halber das Verfahren PIN/TAN verwendet, da es von den meisten
 * Banken unterstuetzt wird.
 * 
 * Trage vor dem Ausfuehren des Programms die Zugangsdaten zu deinem Konto ein.
 */
public class OnlineBankingAccount {

    /**
     * eXist runs FinTS calls on many HTTP threads. hbci4j 4.x keeps message
     * bundles in thread/client state – global init/done races cause
     * ResourceBundle NPEs. Serialize kernel use and prefer initThread.
     */
    /** Ein Dialog zur Zeit. Unterkonten teilen sich den Keystore und dürfen ihn nicht parallel schreiben. */
    static final ReentrantLock HBCI_LOCK = new ReentrantLock();

    static boolean dialogHeldByOther() {
        return HBCI_LOCK.isLocked() && !HBCI_LOCK.isHeldByCurrentThread();
    }

    /** @return true, wenn dieser Aufruf die Sperre neu genommen hat */
    static boolean acquireDialog() {
        if (HBCI_LOCK.isHeldByCurrentThread()) {
            return false;
        }
        HBCI_LOCK.lock();
        return true;
    }

    static void releaseDialog() {
        if (HBCI_LOCK.isHeldByCurrentThread()) {
            HBCI_LOCK.unlock();
        }
    }

    /**
     * Dies ist der Message Handler.
     */
    private MessageHandler messageHandler = null;

    /**
     * Die zu verwendende HBCI-Version.
     */
    private final static HBCIVersion VERSION = HBCIVersion.HBCI_300;

    private ClassLoader previousContextClassLoader = null;
    private boolean hbciThreadInitialized = false;

    // Das Handle ist die eigentliche HBCI-Verbindung zum Server
    HBCIHandler handle = null;
    HBCIPassport passport = null;
    Konto konto = null;

    String Country; 
    String Blz;
    String Bic;
    String Iban;
    Integer Port;
    String BankAccount;
    String BankUserID;
    String CustomerID;
    String Secret;
    Integer AuthType; 
    String Pin; 
    String PassportURL;
    String MessageUrl; 
    String ResponseUrl; 
    String AuthHeaderValue;
    String Mode;
    Boolean Debug;
    /** Letzte NEED_PT_SECMECH-Optionen der Bank (code,name), fuer Probe-Ausgabe. */
    private final java.util.List<String[]> lastSecMechs = new java.util.ArrayList<>();
    private String lastSelectedSecMech = "";

    /*
Aufbau des 
Geschäftsvorfall-Codes:
1. Stelle : Geschäftssparte
    0 = Inlandszahlungsverkehr
    1 = Inlandszahlungsverkehr
    2 = Auslandsgeschäft
    3 = Wertpapiergeschäft
    4 = Devisengeschäft
    5 = MAOBE
    6 = Reserve
    7 = Reserve
    8 = Sonstige
    9 = Unstrukturierte Belegung
2. Stelle: Geschäftsvorfallart gemäß nachfolgender Tabelle
3. Stelle: Geschäftsvorfallart gemäß nachfolgender Tabelle
*/
    private static final HashMap<String, String> gvcMap;
    static {
        gvcMap = new HashMap<>();
        gvcMap.put("008", "Dauerauftrag Belastung");
        gvcMap.put("082", "Einzahlungen");
        gvcMap.put("083", "Auszahlungen");
        gvcMap.put("104", "Einzelbuchung Soll, SEPA B2B");
        gvcMap.put("105", "Einzelbuchung Soll, SEPA Core");
        gvcMap.put("108", "Rückbelastung Soll, SEPA B2B");
        gvcMap.put("109", "Rückbelastung Soll, SEPA Core");
        gvcMap.put("116", "Einzelbuchung Soll");
        gvcMap.put("118", "Einzelbuchung Soll");
        gvcMap.put("119", "Einzelbuchung Spende (SEPA Purpose Code: CHAR)");
        gvcMap.put("152", "Einzelbuchung Dauerauftrag");
        gvcMap.put("153", "Einzelbuchung Haben, Lohn, Gehalts, Rentengutschrift");
        gvcMap.put("154", "Einzelbuchung Haben, Vermögenswirksame Leistungen");
        gvcMap.put("156", "Einzelbuchung Haben, Überweisung öffentlicher Kassen");
        gvcMap.put("159", "Retoure Haben für unanbringliche SEPA Überweisung");
        gvcMap.put("160", "Rücküberweisung (wegen Rückruf)");
        gvcMap.put("166", "Einzelbuchung Haben");
        gvcMap.put("168", "Einzelbuchung Haben");
        gvcMap.put("169", "Einzelbuchung Spende(SEPA Purpose Code: CHAR)");
        gvcMap.put("171", "Einzelbuchung Haben, SEPA Core");
        gvcMap.put("174", "Einzelbuchung Haben, SEPA B2B");
        gvcMap.put("177", "Online Einzelbuchung Soll");
        gvcMap.put("181", "Wiedergutschrift Haben, SEPA Core");
        gvcMap.put("184", "Wiedergutschrift Haben, SEPA B2B");
        gvcMap.put("188", "Sammler Soll [Reserviert]");
        gvcMap.put("189", "Sammler Haben");
        gvcMap.put("191", "Sammler Soll");
        gvcMap.put("192", "Sammler Haben Core");
        gvcMap.put("193", "Soll, SEPA Reversal");
        gvcMap.put("194", "Sammler Haben");
        gvcMap.put("195", "Sammler Soll, SEPA Core");
        gvcMap.put("196", "Sammler Haben, SEPA B2B");
        gvcMap.put("197", "Sammler Soll, SEPA B2B");
        gvcMap.put("801", "Scheckkarte");
        gvcMap.put("802", "Scheckheft");
        gvcMap.put("803", "Depotverwahrung");
        gvcMap.put("804", "Dauerauftragsgebühren");
        gvcMap.put("805", "Abschluß");
        gvcMap.put("806", "Porto/Zustellgebühren");
        gvcMap.put("807", "Preise/Spesen");
        gvcMap.put("808", "Gebühren");
        gvcMap.put("809", "Provisionen");
        gvcMap.put("810", "Mahngebühren");
        gvcMap.put("811", "Kreditkosten");
        gvcMap.put("812", "Stundungszinsen");
        gvcMap.put("813", "Disagio");
        gvcMap.put("814", "Zinsen");
        gvcMap.put("815", "Kapitalisierte Zinsen");
        gvcMap.put("816", "Zinssatzänderung");
        gvcMap.put("817", "Zinsberichtigung");
        gvcMap.put("818", "Abbuchung");
        gvcMap.put("819", "Bezüge");
        gvcMap.put("820", "Übertrag");
        gvcMap.put("821", "Telefon");
        gvcMap.put("822", "Auszahlplan");
        gvcMap.put("823", "Festgeld");
        gvcMap.put("824", "Leihgeld");
        gvcMap.put("825", "Universaldarlehn");
        gvcMap.put("826", "Dynamisches Sparen");
        gvcMap.put("827", "Überschußsparen");
        gvcMap.put("828", "Sparbrief");
        gvcMap.put("829", "Sparplan");
        gvcMap.put("830", "Bonus");
        gvcMap.put("831", "Alte Rechnung");
        gvcMap.put("832", "Hypothek");
        gvcMap.put("833", "Cash Concentrating-Buchung Hauptkonten");
        gvcMap.put("834", "Cash Concentrating-Avisenformation für Nebenkosten");
        gvcMap.put("835", "sonstige nicht definierte GV-Arten");
        gvcMap.put("836", "Reklamationsbuchung");
        gvcMap.put("899", "Storno");
        gvcMap.put("999", "Sonstiges");
    };

    private static final HashMap<String, String> bucMap;
    static {
        bucMap = new HashMap<>();
        // -- List of HBCI UCs --
        bucMap.put("DKBKD", "Detailansicht Bausparkonto (Sparkasse)");
        bucMap.put("DKBKU", "Kontenübersicht Bausparkonten");
        bucMap.put("DKBUM", "Umsätze Bausparvertrag anfordern");
        bucMap.put("DKDIH", "Liste Handelspartner (Makert Maker) anfordern");
        bucMap.put("DKFAF", "Deka-Depot-Fondsaufstellung anfordern");
        bucMap.put("DKKKS", "Abruf Kreditkartensalden");
        bucMap.put("DKKKA", "Abruf von elektronischen Kontoauszügen");
        bucMap.put("DKKAU", "Abruf von elektronischen Kontoauszügen");
        bucMap.put("DKKKU", "Abruf Kreditkartenumsätze");
        bucMap.put("DKPSP", "PIN sperren");
        bucMap.put("DKPAE", "PIN online ändern");
        bucMap.put("DKQUT", "Neue Quote anfordern");
        bucMap.put("DKQUO", "Quote annehmen");
        bucMap.put("DKWGV", "GuV-Analyse");
        bucMap.put("DKWLV", "Liquiditätsvorschau");
        bucMap.put("DKWOP", "Wertpapierorder");
        bucMap.put("DKBAZ", "Bestand der ZV Dateien abrufen");
        bucMap.put("DKZDF", "Freigabe ZV-Dateien");
        bucMap.put("DKZDL", "Löschung ZV-Dateien");
        bucMap.put("GKVPD", "FinTS Verbund-Finanzstatus Detailanzeige");
        bucMap.put("GKVPU", "FinTS Verbund-Finanzstatus Übersicht");
        bucMap.put("HIISA", "Übermittlung eines öffentlichen Schlüssels");
        bucMap.put("HIKIM", "Kreditinstitutsmeldung");
        bucMap.put("HIPRO", "Statusprotokoll rückmelden");
        bucMap.put("HIPROS", "Statusprotokoll Parameter");
        bucMap.put("HISYN", "Synchronisierungsantwort");
        bucMap.put("HKANA", "Alias (Anmeldename) anlegen / ändern");
        bucMap.put("HKANL", "Alias (Anmeldename) löschen");
        bucMap.put("HKAOM", "EU-Überweisung oder Meldeteil");
        bucMap.put("HKAUB",
                "Zahlungsauftrag im Außenwirtschaftsverkehr");
        bucMap.put("HKAZK", "Kartenanzeige");
        bucMap.put("HKBBS", "Bestand terminierter SEPA-Firmeneinzellastschriften anfordern");
        bucMap.put("HKBMB", "Bestand terminierter SEPA-Firmensammellastschriften anfordern");
        bucMap.put("HKCAN", "Kontoumsätze/neue Umsätze (camt)");
        bucMap.put("HKCAZ", "Kontoumsätze im Format camt anfordern / Zeitraum");
        bucMap.put("HKCCM", "SEPA-Sammelüberweisung");
        bucMap.put("HKCCS", "SEPA-Einzelüberweisung");
        bucMap.put("HKCDA", "SEPA-Dauerauftragsänderungsvormerkungen");
        bucMap.put("HKCDN", "FinTS SEPA Dauerüberweisungen ändern");
        bucMap.put("HKCUB", "Bestand der zugelassenen Empfängerkonten für SEPA-Umbuchungen anfordern");
        bucMap.put("HKCUM", "SEPA-Umbuchung auf Referenzkonto");
        bucMap.put("HKCSA", "term. SEPA-Überweisungen ändern");
        bucMap.put("HKCSB", "term. SEPA-Überweisungen abrufen");
        bucMap.put("HKCMB", "term. SEPA-Überweisung Bestand abrufen");
        bucMap.put("HKCME", "term. SEPA-Sammelüberweisung");
        bucMap.put("HKCML", "term. SEPA-Überweisung Bestand löschen");
        bucMap.put("HKCSL", "term. SEPA-Überweisungen löschen");
        bucMap.put("HKCSU", "SEPA-Eilüberweisung");
        bucMap.put("HKCVB", "Bestand vorbereiteter SEPA-Überweisungen abfragen");
        bucMap.put("HKDAB", "Dauerauftragsbestand holen");
        bucMap.put("HKDAE", "Dauerauftrag einrichten");
        bucMap.put("HKDAL", "Dauerauftrag löschen");
        bucMap.put("HKDAN", "Dauerauftrag ändern");
        bucMap.put("HKDBM", "Bestand terminierter SEPA-Sammellastschriften anfordern");
        bucMap.put("HKDBS", "Bestand terminierter SEPA Einzellastschriften anfordern");
        bucMap.put("HKDSB", "FinTS SEPA Bestand rückgabefähiger Lastschriften");
        bucMap.put("HKDSC", "Terminierte SEPA-COR1-Einzellastschrift einreichen");
        bucMap.put("HKDSW", "SEPA-Lastschriftwiderspruch einreichen");
        bucMap.put("HKDMC", "Terminierte SEPA-COR1-Sammellastschrift einreichen");
        bucMap.put("HKDDE", "SEPA-Dauereinzellastschrift einrichten");
        bucMap.put("HKDDN", "SEPA-Dauereinzellastschrift ändern");
        bucMap.put("HKDDU", "SEPA-Dauereinzellastschrift aussetzen");
        bucMap.put("HKDDA", "SEPA-Dauereinzellastschriftänderungsvormerkungen abrufen");
        bucMap.put("HKDDB", "SEPA-Dauereinzellastschriftbestand andordern");
        bucMap.put("HKDDL", "SEPA-Dauereinzellastschriftbestand löschen");
        bucMap.put("HKDWP", "Depotaufstellung anfordern");
        bucMap.put("HKDWU", "Depotumsätze anfordern");
        bucMap.put("HKECA", "Elektronischer Kontoauszug (camt), z. B. für Sammlerauflösung");
        bucMap.put("HKEKA", "elektronischen Kontoauszug abholen");
        bucMap.put("HKEKB", "Elektronischen Kontoauszug beantragen");
        bucMap.put("HKEKP", "elektronischen Kontoauszug abholen PDF");
        bucMap.put("HKEND", "Dialogende");
        bucMap.put("HKFDA", "Finanzdatenformat anfordern");
        bucMap.put("HKFDB", "Bearbeitungsstatus Finanzdatenformat anfordern");
        bucMap.put("HKFDL", "Finanzdatenformatliste anfordern");
        bucMap.put("HKFDS", "Finanzdatenformat senden");
        bucMap.put("HKFGA", "Festgeldanlage ändern");
        bucMap.put("HKFGB", "Festgeldbestand anfordern");
        bucMap.put("HKFGK", "Festgeldkonditionen anfordern");
        bucMap.put("HKFGN", "Festgeldneuanlage");
        bucMap.put("HKFGP", "Festgeldanlage prolongieren");
        bucMap.put("HKFGW", "Festgeldneuanlage widerrufen");
        bucMap.put("HKFPO", "Festpreisorder (Eigenhandel)");
        bucMap.put("HKFRD", "Freistellungsdaten abfragen");
        bucMap.put("HKIDN", "Identifikation");
        bucMap.put("HKIPE", "Terminierte SEPA-Instant Payment Sammelzahlung");
        bucMap.put("HKIPM", "SEPA-Instant Payment Sammelzahlung");
        bucMap.put("HKIPZ", "Instant Payment Zahlung (Echtzeitüberweisung)");
        bucMap.put("HKISA", "Anforderung eines öffentlichen Schlüssels");
        bucMap.put("HKISS", "SEPA-Instant Payment Sammelzahlung Status");
        bucMap.put("HKKAN", "Neue Kontoumsätze holen");
        bucMap.put("HKKAU", "Übersicht Kontoauszüge holen");
        bucMap.put("HKKAZ", "Kontoumsätze holen");
        bucMap.put("HKKDM", "Kundenmeldung");
        bucMap.put("HKKIF", "Kontoinformation abrufen");
        bucMap.put("HKLAS", "Lastschrift");
        bucMap.put("HKLSW", "Lastschriftwiderspruch");
        bucMap.put("HKNEZ", "Neuemission zeichnen (Neuemissionen)");
        bucMap.put("HKOAN", "Orderanzeige anfordern");
        bucMap.put("HKPAE", "PIN online ändern");
        bucMap.put("HKPPD", "Prepaid-Karte (Handy) aufladen");
        bucMap.put("HKPRO", "Statusprotokoll holen");
        bucMap.put("HKQTG",
                "elektronische Quittung für den erfolgreichen Abruf von elektronischen Kontoauszügen senden");
        bucMap.put("HKSAL", "Saldo holen");
        bucMap.put("HKSLA", "Sammellastschrift");
        bucMap.put("HKSLB", "Terminierte Sammellastschrift Bestand");
        bucMap.put("HKSLE", "Terminierte Sammellastschrift einreichen");
        bucMap.put("HKSLL", "Terminierte Sammellastschrift löschen");
        bucMap.put("HKSPA", "SEPA-Kontoverbindung anfordern");
        bucMap.put("HKSSP", "Schlüsselsperre");
        bucMap.put("HKSTP", "Euro-Überweisung");
        bucMap.put("HKSUB", "Sammelüberweisung");
        bucMap.put("HKSYN", "Synchronisierungsnachricht");
        bucMap.put("HKTAB", "TAN-Medien-Bestand anzeigen");
        bucMap.put("HKTAU", "TAN-Generator an-/ummelden");
        bucMap.put("HKTAZ",
                "TAN-Verbrauchsinformationen anfordern / Liste der bereits verwendeten TAN-Nummern anzeigen");
        bucMap.put("HKTML", "TAN-Medium deaktivieren/löschen");
        bucMap.put("HKTSB", "Terminierte Sammelüberweisung Bestand");
        bucMap.put("HKTSE", "Terminierte Sammelüberweisung einreichen");
        bucMap.put("HKTSL", "Terminierte Sammelüberweisung löschen");
        bucMap.put("HKTUA", "Terminüberweisung ändern");
        bucMap.put("HKTUB", "Bestand an Terminüberweisungen holen");
        bucMap.put("HKTUE", "Terminüberweisung einrichten");
        bucMap.put("HKTUL", "Terminüberweisung löschen");
        bucMap.put("HKUEB", "Einzelüberweisung");
        bucMap.put("HKUMB", "Umbuchung");
        bucMap.put("HKUTA", "Übersicht institutsverwalteter Aufträge");
        bucMap.put("HKVVB", "Verarbeitungsvorbereitung");
        bucMap.put("HKWEK", "Willenserklärung des Kunden");
        bucMap.put("HKWFO", "Fondsorder (Fonds)");
        bucMap.put("HKWPD", "Wertpapierdepotaufstellung holen");
        bucMap.put("HKWPU", "Depotumsätze holen");
        bucMap.put("HKWPK", "Wertpapierkursabfrage");
        bucMap.put("HKWPO", "Wertpapierorder (Aktien, Renten, Optionsscheine)");
        bucMap.put("HKWPR", "Wertpapierreferenznummern holen");
        bucMap.put("HKWPS", "Orderstreichung");
        bucMap.put("HKWSD", "Wertpapierstammdaten anfordern");
        bucMap.put("HKWSO", "Orderstatus anfordern");
        // -- List of SEPA UCs --
        bucMap.put("HKSPA", "SEPA Kontoverbindungen anfordern");
        bucMap.put("HKCCS", "SEPA-Einzelüberweisung einreichen");
        bucMap.put("HKCSE", "Terminierte SEPA-Überweisung");
        bucMap.put("HKCSA", "Terminierte SEPA-Überweisung ändern");
        bucMap.put("HKCSB", "Bestand terminierter SEPA-Überweisungen anfordern");
        bucMap.put("HKCSL", "Löschung terminierte SEPA-Überweisungen");
        bucMap.put("HKCDE", "SEPA-Dauerauftrag einrichten");
        bucMap.put("HKCDN", "SEPA-Dauerauftragsänderung");
        bucMap.put("HKCDU", "SEPA-Dauerauftragsaussetzung");
        bucMap.put("HKCDB", "SEPA-Dauerauftragsbestand anfordern");
        bucMap.put("HKCDA", "SEPA-Dauerauftragsänderungsvormerkungen anfordern");
        bucMap.put("HKCDL", "SEPA-Dauerauftragslöschung");
        bucMap.put("HKCVE", "Vorbereitete SEPA-Überweisung anlegen");
        bucMap.put("HKCVA", "Vorbereitete SEPA-Überweisung ändern");
        bucMap.put("HKCVB", "Bestand vorbereitete SEPA-Überweisung anzeigen");
        bucMap.put("HKCVL", "Vorbereitete SEPA-Überweisung löschen");
        bucMap.put("HKEUE", "EURO-Expresszahlungen online übertragen");
        bucMap.put("HKIPZ", "SEPA-Instant Payment Zahlung");
        bucMap.put("HKIPS", "SEPA-Instant Payment Status anfordern");
        bucMap.put("HKCCM", "SEPA-Sammelüberweisung einreichen");
        bucMap.put("HKCME", "Einreichung terminierter SEPA-Sammelüberweisung");
        bucMap.put("HKCMB", "Bestand terminierter SEPA-Sammelüberweisungen abrufen");
        bucMap.put("HKCML", "Löschung terminierter SEPA-Sammelüberweisungen");
        bucMap.put("HKCDS", "SEPA Einzellastschrift einreichen");
        bucMap.put("HKDSW", "SEPA-Lastschriftwiderspruch");
        bucMap.put("HKDSB", "Bestand rückgabefähiger SEPA-Lastschriften");
        bucMap.put("HKDSE", "Einreichung terminierter SEPA-Einzellastschriften");
        bucMap.put("HKDSA", "Änderung terminierter SEPA-Einzellastschriften");
        bucMap.put("HKDBS", "Bestand terminierter SEPA-Einzellastschriften abrufen");
        bucMap.put("HKDSL", "Terminierte SEPA-Einzellastschriften löschen");
        bucMap.put("HKBSE", "Einreichung terminierter SEPA-Firmeneinzellastschriften");
        bucMap.put("HKBSA", "Änderung terminierter SEPA-Firmeneinzellastschriften");
        bucMap.put("HKBBS", "Bestand terminierter SEPA-Firmeneinzellastschriften abrufen");
        bucMap.put("HKBSL", "Terminierte SEPA-Firmeneinzellastschriften löschen");
        bucMap.put("HKDME", "Terminierte SEPA Sammellastschrift einreichen");
        bucMap.put("HKBME", "Terminierte SEPA Firmensammellastschrift einreichen");
        bucMap.put("HKDMB", "Bestand terminierter SEPA-Sammellastschriften abrufen");
        bucMap.put("HKDML", "Löschung terminierter SEPA-Sammellastschriften");
        bucMap.put("HKBMB", "Bestand terminierter SEPA Firmensammellastschriften anfordern");
        bucMap.put("HKBML", "Terminierte SEPA Firmensammellastschrift löschen");
        bucMap.put("HKCDM", "SEPA Sammellastschrift einreichen");
        bucMap.put("HKPOF", "Postfach Nachrichtenliste anfordern");
        bucMap.put("HKKAA", "Postfach Nachrichten anfordern");
        // -- sonstiges --
        bucMap.put("HFRD", "Abfrage Freistellungsdaten");
        bucMap.put("HKTAN", "Zwei-Schritt-TAN-Einrichtung");
        bucMap.put("HKPSP", "PIN-Sperre");
        bucMap.put("HKPSA", "PIN-Sperre aufheben");
    }

    private static final java.text.SimpleDateFormat isoDateFormat = new java.text.SimpleDateFormat("yyyy-MM-dd");

    private static final java.text.SimpleDateFormat isoDateTimeFormat = new java.text.SimpleDateFormat(
            "yyyy-MM-dd'T'hh:mm:ss");

    public OnlineBankingAccount (String Country, Integer Port, String Blz, String Bic, String Iban, String BankAccount, String BankUserID, String CustomerID,
        String Secret, Integer AuthType, String Pin, String PassportURL, 
        String MessageUrl, String ResponseUrl, String AuthHeaderValue, String Mode, Boolean Debug){

        this.Country = Country;
        this.Port = Port;
        this.Blz = Blz;
        this.Bic = Bic;
        this.Iban = Iban;
        this.BankAccount = BankAccount;
        this.BankUserID = BankUserID;
        this.CustomerID = CustomerID;
        this.Secret = Secret;
        this.Pin = Pin;
        this.AuthType = AuthType;
        this.PassportURL = PassportURL;
        this.MessageUrl = MessageUrl;
        this.ResponseUrl = ResponseUrl;
        this.AuthHeaderValue = AuthHeaderValue;
        this.Mode = (Mode == null || Mode.trim().length() == 0) ? "interactive" : Mode.trim().toLowerCase();
        this.Debug = Debug;

        if (MessageUrl == null || ResponseUrl == null)
            messageHandler = new ConsoleMessageHandler();
        else
            messageHandler = new HttpMessageHandler(MessageUrl, ResponseUrl, AuthHeaderValue);
    }

    private boolean isAutoMode() {
        return "auto".equalsIgnoreCase(Mode);
    }

    private String requestTan(String challengeXml, String challengeType) {
        messageHandler.sendChallenge(challengeXml);
        if (isAutoMode()) {
            throw new ScaRequiredException(challengeType, challengeXml);
        }
        String tan = messageHandler.readMessage();
        return tan;
    } 


    /**
     * initialize
     * 
     * @param args
     * @throws Exception
     */
    // https://groups.google.com/g/hbci4java/c/Ug4Hxu7npRY
    public String initialize() throws Exception {
        StringBuilder sb = new StringBuilder();

        // HBCI4Java initialisieren
        // In "props" koennen optional Kernel-Parameter abgelegt werden, die in der
        // Klasse
        // org.kapott.hbci.manager.HBCIUtils (oben im Javadoc) beschrieben sind.
        startHbciThread();

        /*
  private final static Map<Integer,String> settings = new HashMap<Integer,String>()
  {{
    // Demo-Konto bei der ApoBank
    put(HBCICallback.NEED_COUNTRY,         "DE");
    put(HBCICallback.NEED_BLZ,             "30060601");
    put(HBCICallback.NEED_CUSTOMERID,      "0001956434");
    put(HBCICallback.NEED_FILTER,          "Base64");
    put(HBCICallback.NEED_HOST,            "hbcibanking.apobank.de/fints_pintan/receiver");
    put(HBCICallback.NEED_PASSPHRASE_LOAD, "test");
    put(HBCICallback.NEED_PASSPHRASE_SAVE, "test");
    put(HBCICallback.NEED_PORT,    &nbs
  }}
    */

        /** HBCI Initialisierung per Code:
HBCIUtils.init(null,null,new MyCallback());
HBCIUtils.setParam("client.connection.localPort",null);
HBCIUtils.setParam("log.loglevel.default","2");
HBCIUtils.setParam("client.passport.default","PinTan");
HBCIUtils.setParam("client.passport.PinTan.filename","my_passport_pintan.dat");
HBCIUtils.setParam("client.passport.PinTan.checkcert","1");
HBCIUtils.setParam("client.passport.PinTan.certfile",null);
HBCIUtils.setParam("client.passport.PinTan.init","1");
HBCIUtils.setParam("client.passport.hbciversion.default","plus");
passport=AbstractHBCIPassport.getInstance();
passport.clearBPD(); // test
passport.clearUPD(); // test
hbciHandle = new HBCIHandler(HBCIUtils.getParam("client.passport.hbciversion.default"),passport); 
        */

        // In der Passport-Datei speichert HBCI4Java die Daten des Bankzugangs
        // (Bankparameterdaten, Benutzer-Parameter, etc.).
        // Die Datei kann problemlos geloescht werden. Sie wird beim naechsten mal
        // automatisch neu erzeugt,
        // wenn der Parameter "client.passport.PinTan.init" den Wert "1" hat (siehe
        // unten).
        if (PassportURL == null || PassportURL.trim().length() == 0) {
            throw new HBCI_Exception("Passport path is empty – set Passport/@url to an absolute path or leave blank for EXIST_HOME/docman-passports.");
        }
        final File passportFile = resolvePassportFile();
        File parent = passportFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new HBCI_Exception("Cannot create passport directory: " + parent.getAbsolutePath());
        }
        if (parent != null && !parent.canWrite()) {
            throw new HBCI_Exception("Passport directory is not writable: " + parent.getAbsolutePath());
        }
        this.PassportURL = passportFile.getAbsolutePath();
        System.out.println("### passportURL '" + PassportURL + "' mode=" + Mode + " auth=" + AuthType);

        // Wir setzen die Kernel-Parameter zur Laufzeit. Wir koennten sie alternativ
        // auch oben in "props" setzen.
        HBCIUtils.setParam("client.passport.default", "PinTan"); // Legt als Verfahren PIN/TAN fest.
        HBCIUtils.setParam("client.passport.PinTan.init", "1"); // Stellt sicher, dass der Passport initialisiert wird
        HBCIUtils.setParam("client.passport.PinTan.filename", PassportURL);

        // Erzeugen des Passport-Objektes (documented pattern: params + getInstance()).
        // QR/photo-TAN (SecMech 955) can already surface during init; unwrap SCA.
        passport = openPinTanPassport(passportFile);

        Konto[] openedAccounts = passport.getAccounts();
        if (openedAccounts == null || openedAccounts.length == 0)
            System.out.println("### passport is empty.");
        else
            System.out.println("### passport for accounts '" + openedAccounts[0] + "' opened ("
                    + openedAccounts.length + ").");

        // Konfigurieren des Passport-Objektes.
        // Das kann alternativ auch alles ueber den Callback unten geschehen

        // Das Land.
        passport.setCountry(Country);

        // Server-Adresse: BLZ-Tabelle liefert oft "https://host/" – Hibiscus/DB erwarten host[/path].
        BankInfo info = HBCIUtils.getBankInfo(Blz.toString());
        String host = normalizePinTanHost(info != null ? info.getPinTanAddress() : null);
        if (host.isEmpty()) {
            throw new HBCI_Exception("No PinTan host for BLZ " + Blz);
        }
        passport.setHost(host);
        messageHandler.sendMessage("HOST = " + host);

        // TCP-Port des Servers. Bei PIN/TAN immer 443, da das ja ueber HTTPS laeuft.
        passport.setPort(Integer.parseInt(Port.toString()));

        // Art der Nachrichten-Codierung. Bei Chipkarte/Schluesseldatei wird
        // "None" verwendet. Bei PIN/TAN kommt "Base64" zum Einsatz.
        passport.setFilterType("Base64");

        try {
            // Verbindung zum Server aufbauen
            try {
                handle = new HBCIHandler(VERSION.getId(), passport);
            }
            catch (Exception e) {
                String causes = e.toString();
                Throwable cur = e.getCause();
                int depth = 0;
                while (cur != null && depth++ < 8) {
                    causes = causes + " | cause: " + cur.toString();
                    cur = cur.getCause();
                }
                messageHandler.sendMessage("Server HBCI-connect failed: " + causes + ". Passport: " + passport);
                return error(passport, handle, "Server HBCI-connect failed. " + causes);
            }

            messageHandler.sendMessage("HBCI-Server passport: " + passport);

            // Wir verwenden einfach das erste Konto, welches wir zur Benutzerkennung finden
            Konto[] konten = passport.getAccounts();
            if (konten == null || konten.length == 0) {
                return error(passport, handle, "No accouts found. ");
            } else {
                messageHandler.sendMessage("Anzahl Konten: " + konten.length);

                for (int i = 0; i < konten.length; i++) {
                    String number = stringValueRaw(konten[i].number);
                    String withSub = number + stringValueRaw(konten[i].subnumber);
                    if (accountNumbersMatch(BankAccount, number) || accountNumbersMatch(BankAccount, withSub))
                        konto = konten[i];
                }
            }

            if (konto == null) {
                String errorMsg = "No account '" + stringValue(BankAccount) + "' given. Possible accounts are:";
                for (int i = 0; i < konten.length; i++) {
                    errorMsg += " Konto #" + i + ":" + stringValue(konten[i].number);
                    errorMsg += " bzw. #" + stringValue(konten[i].number) + stringValue(konten[i].subnumber);
                }
                return error(passport, handle, errorMsg);
            } else {
                enrichKontoFromConfig(konto);
                sb.append("Mit Konto '" + konto + "' verbunden (requested: " + stringValueRaw(BankAccount) + ").");
            } /* konto given */
        } catch (Exception e) {
            messageHandler.sendMessage("Exception: " + e.toString());
            sb.append(e.toString());
        
            // Sicherstellen, dass sowohl Passport als auch Handle nach Beendigung
            // geschlossen werden.
            close();
        } finally {

        }

        return sb.toString();
    }

    /**
     * Diagnose FinTS connection without requiring a successful account match.
     * Exactly one login attempt; caller must not retry automatically.
     */
    public String probe(String configuredHostname) throws Exception {
        StringBuilder xml = new StringBuilder();
        xml.append("<FinTSProbe hbci-module=\"").append(OnlineBankingModule.VERSION).append("\"");
        String step = "host";
        String host = normalizePinTanHost(configuredHostname);
        boolean hostResolved = false;
        boolean connected = false;
        boolean fintsAvailable = false;
        Integer port = Port != null ? Port : 443;

        try {
            startHbciThread();

            BankInfo info = null;
            try {
                info = HBCIUtils.getBankInfo(Blz != null ? Blz.toString() : "");
            } catch (Exception ignored) {
            }
            String pinTanHost = info != null ? normalizePinTanHost(info.getPinTanAddress()) : "";
            if (pinTanHost.length() > 0) {
                fintsAvailable = true;
            }
            if (host.length() == 0 && pinTanHost.length() > 0) {
                host = pinTanHost;
            }
            if (host.length() == 0) {
                xml.append(" status=\"failed\" step=\"host\">");
                xml.append("<Connection host=\"\" hostResolved=\"false\" port=\"").append(port)
                        .append("\" connected=\"false\" blz=\"").append(attr(Blz))
                        .append("\" fintsAvailable=\"").append(fintsAvailable).append("\"/>");
                xml.append("<Error step=\"host\">Hostname fehlt und BLZ liefert keine PinTan-Adresse.</Error>");
                xml.append("</FinTSProbe>");
                return xml.toString();
            }

            String resolveHost = dnsHost(host);
            try {
                java.net.InetAddress.getByName(resolveHost);
                hostResolved = true;
            } catch (Exception e) {
                xml.append(" status=\"failed\" step=\"host\">");
                xml.append("<Connection host=\"").append(attr(host)).append("\" hostResolved=\"false\" port=\"")
                        .append(port).append("\" connected=\"false\" blz=\"").append(attr(Blz))
                        .append("\" fintsAvailable=\"").append(fintsAvailable).append("\"/>");
                xml.append("<Error step=\"host\">Hostname nicht aufloesbar (").append(attr(resolveHost))
                        .append("): ").append(attr(e.toString())).append("</Error></FinTSProbe>");
                return xml.toString();
            }

            step = "port";
            if (port == null || port.intValue() <= 0 || port.intValue() > 65535) {
                xml.append(" status=\"failed\" step=\"port\">");
                xml.append("<Connection host=\"").append(attr(host)).append("\" hostResolved=\"true\" port=\"")
                        .append(stringValueRaw(port)).append("\" connected=\"false\" blz=\"").append(attr(Blz))
                        .append("\" fintsAvailable=\"").append(fintsAvailable).append("\"/>");
                xml.append("<Error step=\"port\">Port ungueltig.</Error></FinTSProbe>");
                return xml.toString();
            }

            step = "fints";
            if (!fintsAvailable && (configuredHostname == null || configuredHostname.trim().length() == 0)) {
                xml.append(" status=\"failed\" step=\"fints\">");
                xml.append("<Connection host=\"").append(attr(host)).append("\" hostResolved=\"true\" port=\"")
                        .append(port).append("\" connected=\"false\" blz=\"").append(attr(Blz))
                        .append("\" fintsAvailable=\"false\"/>");
                xml.append("<Error step=\"fints\">Kein FinTS/PinTan fuer BLZ gefunden.</Error></FinTSProbe>");
                return xml.toString();
            }
            if (!fintsAvailable && configuredHostname != null && configuredHostname.trim().length() > 0) {
                fintsAvailable = true; // explicit hostname counts as FinTS endpoint candidate
            }

            if (PassportURL == null || PassportURL.trim().length() == 0) {
                throw new HBCI_Exception("Passport path is empty");
            }
            final File passportFile = resolvePassportFile();
            File parent = passportFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            this.PassportURL = passportFile.getAbsolutePath();
            HBCIUtils.setParam("client.passport.default", "PinTan");
            HBCIUtils.setParam("client.passport.PinTan.init", "1");
            HBCIUtils.setParam("client.passport.PinTan.filename", PassportURL);

            step = "login";
            passport = openPinTanPassport(passportFile);
            passport.setCountry(Country != null ? Country : "DE");
            passport.setHost(host);
            passport.setPort(port);
            passport.setFilterType("Base64");

            try {
                handle = new HBCIHandler(VERSION.getId(), passport);
            } catch (Exception firstHandler) {
                ScaRequiredException sca = findSca(firstHandler);
                if (sca != null) {
                    throw sca;
                }
                if (messageHandler != null) {
                    messageHandler.sendMessage("PASSPORT open failed, file kept: " + passportFile.getAbsolutePath());
                }
                throw new HBCI_Exception(
                        "Fehler beim Erzeugen eines HBCIHandler Objektes: " + causeChain(firstHandler),
                        firstHandler);
            }
            connected = true;

            xml.append(" status=\"ok\" step=\"accounts\">");
            xml.append("<Connection host=\"").append(attr(host)).append("\" hostResolved=\"")
                    .append(hostResolved).append("\" port=\"").append(port)
                    .append("\" connected=\"").append(connected).append("\" blz=\"").append(attr(Blz))
                    .append("\" fintsAvailable=\"").append(fintsAvailable).append("\"/>");

            appendSecMechsXml(xml);
            if (lastSelectedSecMech.length() > 0) {
                xml.append("<SelectedSecMech code=\"").append(attr(lastSelectedSecMech)).append("\"/>");
            }

            xml.append("<Login ok=\"true\" userId=\"").append(attr(BankUserID)).append("\" customerId=\"")
                    .append(attr(CustomerID)).append("\"/>");

            Konto[] konten = passport.getAccounts();
            String suggestedNumber = "";
            xml.append("<Accounts>");
            if (konten != null) {
                for (int i = 0; i < konten.length; i++) {
                    String number = stringValueRaw(konten[i].number);
                    String sub = stringValueRaw(konten[i].subnumber);
                    xml.append("<Account number=\"").append(attr(number)).append("\" subnumber=\"")
                            .append(attr(sub)).append("\" iban=\"").append(attr(konten[i].iban))
                            .append("\" bic=\"").append(attr(konten[i].bic)).append("\" name=\"")
                            .append(attr(stringValueRaw(konten[i].name))).append("\" currency=\"")
                            .append(attr(konten[i].curr)).append("\"/>");
                    if (suggestedNumber.length() == 0 && (sub == null || sub.trim().length() == 0
                            || "00".equals(sub.trim()) || "0".equals(sub.trim()))) {
                        suggestedNumber = number;
                    }
                }
                if (suggestedNumber.length() == 0 && konten.length > 0) {
                    suggestedNumber = stringValueRaw(konten[0].number);
                }
            }
            xml.append("</Accounts>");
            if (BankAccount != null && BankAccount.trim().length() > 0) {
                suggestedNumber = BankAccount.trim();
            }

            xml.append("<BusinessTransactions>");
            try {
                Properties jobs = handle.getSupportedLowlevelJobs();
                if (jobs != null) {
                    java.util.Enumeration<?> keys = jobs.propertyNames();
                    while (keys.hasMoreElements()) {
                        String code = String.valueOf(keys.nextElement());
                        String name = bucMap.containsKey(code) ? bucMap.get(code) : jobs.getProperty(code, code);
                        xml.append("<GV code=\"").append(attr(code)).append("\" name=\"").append(attr(name))
                                .append("\" available=\"true\"/>");
                    }
                }
            } catch (Exception ignored) {
            }
            xml.append("</BusinessTransactions>");

            xml.append("<SuggestedOnlineBanking>");
            xml.append("<Hostname>").append(xmlText(host)).append("</Hostname>");
            xml.append("<Port>").append(port).append("</Port>");
            if (suggestedNumber.length() > 0) {
                xml.append("<AccountNumber>").append(xmlText(suggestedNumber)).append("</AccountNumber>");
            }
            xml.append("<Passport url=\"").append(attr(PassportURL)).append("\"/>");
            xml.append("<Procedures>");
            // DKB u. a. liefern Highlevel-Jobnamen (KUmsZeit, UebSEPA), nicht nur HK*/DK*.
            // Docman-relevante zuerst; default enabled=true (UI kann abwählen).
            String[] preferred = new String[] {
                    "HKKAZ", "KUmsZeit", "KUmsAll", "KUmsZeitCamt", "HKCAZ",
                    "HKCCS", "UebSEPA", "HKUEB",
                    "HKDSE", "LastSEPA", "HKDSN", "LastB2BSEPA",
                    "HKCUM", "UmbSEPA",
                    "HKSAL", "Saldo",
                    "HKIPP", "TAN2Step", "HKTAN"
            };
            java.util.HashSet<String> skipProc = new java.util.HashSet<>();
            for (String s : new String[] {
                    "HKSYN", "HKIDN", "HKEND", "HKVVB", "HISYN", "Status", "Receipt", "AccInfo"
            }) {
                skipProc.add(s);
            }
            java.util.LinkedHashSet<String> seenProc = new java.util.LinkedHashSet<>();
            try {
                Properties jobs = handle.getSupportedLowlevelJobs();
                if (jobs != null) {
                    for (String code : preferred) {
                        if (jobs.containsKey(code) || jobs.getProperty(code) != null) {
                            String name = bucMap.containsKey(code) ? bucMap.get(code) : jobs.getProperty(code, code);
                            xml.append("<Procedure code=\"").append(attr(code)).append("\" name=\"")
                                    .append(attr(name)).append("\" enabled=\"true\"/>");
                            seenProc.add(code);
                        }
                    }
                    java.util.Enumeration<?> keys = jobs.propertyNames();
                    while (keys.hasMoreElements()) {
                        String code = String.valueOf(keys.nextElement());
                        if (seenProc.contains(code) || skipProc.contains(code)) {
                            continue;
                        }
                        // Lowlevel HK*/DK* und Highlevel-Jobnamen der Bank (z. B. KUmsZeit).
                        boolean lowlevel = code.startsWith("HK") || code.startsWith("DK");
                        boolean highlevel = code.length() > 0 && Character.isUpperCase(code.charAt(0))
                                && !code.startsWith("HI");
                        if (!(lowlevel || highlevel)) {
                            continue;
                        }
                        String name = bucMap.containsKey(code) ? bucMap.get(code) : jobs.getProperty(code, code);
                        xml.append("<Procedure code=\"").append(attr(code)).append("\" name=\"")
                                .append(attr(name)).append("\" enabled=\"true\"/>");
                        seenProc.add(code);
                    }
                }
            } catch (Exception ignored) {
            }
            xml.append("</Procedures>");

            Konto probeKonto = pickKontoForProbe(konten, suggestedNumber);
            if (probeKonto != null) {
                enrichKontoFromConfig(probeKonto);
            }
            StringBuilder discoveryXml = new StringBuilder();
            int historyDays = discoverHistoryDays(discoveryXml, probeKonto);
            // Bank-Maximum (z. B. BPD 790) nur als Discovery; Vorschlag für Interactive-Update begrenzen
            // (sonst Proxy-/Browser-Timeouts bei Deutsche Bank u. a.).
            int suggestedHistory = historyDays > 90 ? 90 : historyDays;
            if (suggestedHistory < 1) {
                suggestedHistory = 90;
            }
            xml.append("<Parameters>");
            xml.append("<Parameter name=\"historyDays\">").append(suggestedHistory).append("</Parameter>");
            xml.append("<Parameter name=\"updateIntervalHours\" enabled=\"true\">24</Parameter>");
            xml.append("</Parameters>");
            xml.append("</SuggestedOnlineBanking>");
            xml.append(discoveryXml);
            xml.append("</FinTSProbe>");
            return xml.toString();
        } catch (ScaRequiredException sca) {
            throw sca;
        } catch (Exception e) {
            StringBuilder fail = new StringBuilder();
            fail.append("<FinTSProbe hbci-module=\"").append(OnlineBankingModule.VERSION)
                    .append("\" status=\"failed\" step=\"").append(attr(step)).append("\">");
            fail.append("<Connection host=\"").append(attr(host)).append("\" hostResolved=\"")
                    .append(hostResolved).append("\" port=\"").append(port)
                    .append("\" connected=\"").append(connected).append("\" blz=\"").append(attr(Blz))
                    .append("\" fintsAvailable=\"").append(fintsAvailable).append("\"/>");
            fail.append("<Error step=\"").append(attr(step)).append("\">").append(attr(causeChain(e)))
                    .append("</Error>");
            appendSecMechsXml(fail);
            if (lastSelectedSecMech.length() > 0) {
                fail.append("<SelectedSecMech code=\"").append(attr(lastSelectedSecMech)).append("\"/>");
            }
            fail.append("</FinTSProbe>");
            return fail.toString();
        } finally {
            try {
                close();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * BPD-timerange (Tage) lesen; sonst Trial 12/10/9…1 Monate via KUmsAll.
     * Ergebnis als HistoryDiscovery + historyDays (Tage, Monate*30 beim Trial).
     */
    private int discoverHistoryDays(StringBuilder xml, Konto probeKonto) throws ScaRequiredException {
        int fromBpd = readBpdTimerangeDays();
        if (fromBpd > 0) {
            xml.append("<HistoryDiscovery source=\"bpd\" days=\"").append(fromBpd).append("\"/>");
            return fromBpd;
        }
        if (probeKonto == null || handle == null) {
            xml.append("<HistoryDiscovery source=\"fallback\" days=\"90\"/>");
            return 90;
        }
        int[] months = new int[] { 12, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1 };
        Calendar endCal = Calendar.getInstance();
        endCal.add(Calendar.DAY_OF_MONTH, -1);
        Date endDate = endCal.getTime();
        for (int i = 0; i < months.length; i++) {
            int m = months[i];
            Calendar startCal = Calendar.getInstance();
            startCal.add(Calendar.MONTH, -m);
            Date startDate = startCal.getTime();
            try {
                if (tryKUmsWindow(probeKonto, startDate, endDate)) {
                    int days = m * 30;
                    xml.append("<HistoryDiscovery source=\"trial\" months=\"").append(m)
                            .append("\" days=\"").append(days).append("\"/>");
                    return days;
                }
            } catch (ScaRequiredException sca) {
                throw sca;
            } catch (Exception e) {
                ScaRequiredException sca = findSca(e);
                if (sca != null) {
                    throw sca;
                }
                if (isHardAuthOrAccountError(e)) {
                    xml.append("<HistoryDiscovery source=\"aborted\" days=\"90\" error=\"")
                            .append(attr(causeChain(e))).append("\"/>");
                    return 90;
                }
                // Zeitraum/Daten → nächstes kleineres Fenster
            }
        }
        xml.append("<HistoryDiscovery source=\"fallback\" days=\"90\"/>");
        return 90;
    }

    private int readBpdTimerangeDays() {
        if (handle == null) {
            return 0;
        }
        try {
            HBCIJob job = handle.newJob("KUmsAll");
            Properties restr = job.getJobRestrictions();
            if (restr == null) {
                return 0;
            }
            String tr = restr.getProperty("timerange");
            if (tr != null && tr.matches("[0-9]{1,4}")) {
                int days = Integer.parseInt(tr);
                return days > 0 ? days : 0;
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    private Konto pickKontoForProbe(Konto[] konten, String suggestedNumber) {
        if (konten == null || konten.length == 0) {
            return null;
        }
        if (suggestedNumber != null && suggestedNumber.trim().length() > 0) {
            String want = suggestedNumber.trim();
            for (int i = 0; i < konten.length; i++) {
                String number = stringValueRaw(konten[i].number);
                String withSub = number + stringValueRaw(konten[i].subnumber);
                if (accountNumbersMatch(want, number) || accountNumbersMatch(want, withSub)) {
                    return konten[i];
                }
            }
        }
        return konten[0];
    }

    private boolean tryKUmsWindow(Konto k, Date startDate, Date endDate) throws Exception {
        HBCIJob umsatzJob = handle.newJob("KUmsAll");
        umsatzJob.setParam("my", k);
        umsatzJob.setParam("startdate", startDate);
        umsatzJob.setParam("enddate", endDate);
        umsatzJob.addToQueue();
        HBCIExecStatus status = handle.execute();
        if (!status.isOK()) {
            String msg = status.toString();
            if (isRangeRelatedError(msg)) {
                return false;
            }
            throw new HBCI_Exception("KUms trial status: " + msg);
        }
        GVRKUms result = (GVRKUms) umsatzJob.getJobResult();
        if (result.isOK()) {
            return true;
        }
        String msg = result.toString();
        if (isRangeRelatedError(msg)) {
            return false;
        }
        throw new HBCI_Exception("KUms trial result: " + msg);
    }

    private static boolean isRangeRelatedError(String msg) {
        if (msg == null) {
            return false;
        }
        String lower = msg.toLowerCase(Locale.GERMAN);
        return lower.contains("zeitraum")
                || lower.contains("timerange")
                || lower.contains("ungültig")
                || lower.contains("ungueltig")
                || lower.contains("invaliduserdata")
                || lower.contains("nicht verfügbar")
                || lower.contains("nicht verfuegbar")
                || lower.contains("zu weit")
                || lower.contains("startdate")
                || lower.contains("enddate")
                || lower.contains("3050")
                || lower.contains("9010")
                || lower.contains("9210");
    }

    private static boolean isHardAuthOrAccountError(Exception e) {
        String msg = causeChain(e).toLowerCase(Locale.GERMAN);
        return msg.contains("falsche pin")
                || msg.contains("pin falsch")
                || msg.contains("pin/tan")
                || msg.contains("sca_required")
                || msg.contains("authentifizierung")
                || msg.contains("gesperrt")
                || msg.contains("zugang gesperrt")
                || msg.contains("my.bic")
                || msg.contains("no account")
                || msg.contains("kein konto");
    }

    /** Speichert Bank-TAN-Verfahren aus NEED_PT_SECMECH und waehlt einen unterstuetzten Code. */
    private String pickSecMech(String options, String preferred) {
        lastSecMechs.clear();
        if (options != null && options.trim().length() > 0) {
            String[] parts = options.split("\\|");
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].trim();
                if (part.length() == 0) {
                    continue;
                }
                int colon = part.indexOf(':');
                String code = colon >= 0 ? part.substring(0, colon).trim() : part;
                String name = colon >= 0 ? part.substring(colon + 1).trim() : code;
                if (code.length() > 0) {
                    lastSecMechs.add(new String[] { code, name });
                }
            }
        }
        if (preferred != null && preferred.trim().length() > 0) {
            String pref = preferred.trim();
            for (int i = 0; i < lastSecMechs.size(); i++) {
                if (pref.equals(lastSecMechs.get(i)[0])) {
                    return pref;
                }
            }
        }
        if (!lastSecMechs.isEmpty()) {
            return lastSecMechs.get(0)[0];
        }
        return preferred != null ? preferred.trim() : "";
    }

    private void appendSecMechsXml(StringBuilder xml) {
        xml.append("<SecMechs>");
        for (int i = 0; i < lastSecMechs.size(); i++) {
            String[] mech = lastSecMechs.get(i);
            xml.append("<SecMech code=\"").append(attr(mech[0])).append("\" name=\"")
                    .append(attr(mech[1])).append("\" available=\"true\"/>");
        }
        try {
            if (passport instanceof org.kapott.hbci.passport.AbstractPinTanPassport) {
                org.kapott.hbci.passport.AbstractPinTanPassport pt =
                        (org.kapott.hbci.passport.AbstractPinTanPassport) passport;
                java.util.Hashtable<String, Properties> mechs = pt.getTwostepMechanisms();
                if (mechs != null) {
                    for (java.util.Map.Entry<String, Properties> e : mechs.entrySet()) {
                        String code = e.getKey();
                        boolean known = false;
                        for (int i = 0; i < lastSecMechs.size(); i++) {
                            if (lastSecMechs.get(i)[0].equals(code)) {
                                known = true;
                                break;
                            }
                        }
                        if (known) {
                            continue;
                        }
                        Properties p = e.getValue();
                        String name = p != null ? p.getProperty("name", code) : code;
                        xml.append("<SecMech code=\"").append(attr(code)).append("\" name=\"")
                                .append(attr(name)).append("\" available=\"true\"/>");
                    }
                }
            }
        } catch (Exception ignored) {
        }
        xml.append("</SecMechs>");
    }

    private static String attr(Object value) {
        return ChallengeMedia.escapeXml(stringValueRaw(value));
    }

    /** Betrag ohne Waehrungssuffix, z.B. "+123,45 EUR" → "123,45". */
    private static String formatSaldoAmount(Value saldo) {
        if (saldo == null) {
            return "";
        }
        try {
            if (saldo.getBigDecimalValue() != null) {
                return saldo.getBigDecimalValue().toPlainString();
            }
        } catch (Exception ignored) {
        }
        String raw = stringValueRaw(saldo).trim();
        if (raw.length() == 0) {
            return "";
        }
        // "+1.234,56 EUR" / "-12.00 EUR"
        String s = raw.replaceFirst("^[+]", "");
        int sp = s.indexOf(' ');
        if (sp > 0) {
            s = s.substring(0, sp);
        }
        return s.trim();
    }

    private static String xmlText(Object value) {
        return ChallengeMedia.escapeXml(stringValueRaw(value));
    }

    /**
     * PinTan-/FinTS-Host fuer passport.setHost: Schema entfernen, optionalen Pfad behalten.
     * z.B. "https://fints.dkb.de/fints" → "fints.dkb.de/fints"
     */
    private static String normalizePinTanHost(String raw) {
        if (raw == null) {
            return "";
        }
        String h = raw.trim();
        h = h.replaceFirst("(?i)^https?://", "");
        int at = h.indexOf('@');
        if (at >= 0 && at + 1 < h.length()) {
            h = h.substring(at + 1);
        }
        return h.trim();
    }

    /** Nur DNS-Hostname (ohne Pfad/Port), z.B. "fints.dkb.de/fints" → "fints.dkb.de". */
    private static String dnsHost(String pinTanHost) {
        String h = normalizePinTanHost(pinTanHost);
        int slash = h.indexOf('/');
        if (slash >= 0) {
            h = h.substring(0, slash);
        }
        int colon = h.indexOf(':');
        if (colon >= 0) {
            h = h.substring(0, colon);
        }
        return h.trim();
    }

    private static void snapshotPassport(File chosen) {
        if (chosen == null || !chosen.isFile() || chosen.length() == 0) {
            return;
        }
        File bak = new File(chosen.getAbsolutePath() + ".bak");
        long bakSize = bak.isFile() ? bak.length() : 0L;
        if (chosen.length() >= bakSize) {
            copyFile(chosen, bak);
        }
    }

    private void restorePassportIfShrunk() {
        if (PassportURL == null || PassportURL.trim().length() == 0) {
            return;
        }
        File file = new File(PassportURL);
        File bak = new File(PassportURL + ".bak");
        long size = file.isFile() ? file.length() : 0L;
        long bakSize = bak.isFile() ? bak.length() : 0L;
        if (bakSize > 200L && size * 2 < bakSize) {
            copyFile(bak, file);
            System.err.println("PASSPORT restored from backup " + bak.getAbsolutePath() + " -> " + file.length());
            if (messageHandler != null) {
                messageHandler.sendMessage("Keystore aus der Sicherung wiederhergestellt (" + file.length() + " Bytes).");
            }
            return;
        }
        if (size > 0L && size >= bakSize) {
            copyFile(file, bak);
        }
    }

    private static void copyFile(File from, File to) {
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(from);
            out = new FileOutputStream(to);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } catch (Exception e) {
            System.err.println("PASSPORT copy failed: " + e);
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Exception ignored) {
            }
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * close
     * 
     * @param args
     * @throws Exception
     */
    public void close() {
        try {
            if (handle != null) {
                handle.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (passport != null) {
                try {
                    passport.saveChanges();
                } catch (Exception saveFailed) {
                    System.err.println("PASSPORT save failed, file kept: " + saveFailed);
                }
                passport.close();
            }
        } catch (Exception ignored) {
        } finally {
            restorePassportIfShrunk();
            konto = null;
            handle = null;
            passport = null;
            stopHbciThread();
        }
    }

    private void startHbciThread() {
        previousContextClassLoader = Thread.currentThread().getContextClassLoader();
        // EXPath jars are not always visible to the request ClassLoader.
        Thread.currentThread().setContextClassLoader(OnlineBankingAccount.class.getClassLoader());
        Locale.setDefault(Locale.GERMANY);
        Properties props = new Properties();
        // TLS-Zertifikate der Bank pruefen (sonst oft undurchsichtige Handler-Fehler).
        props.setProperty("client.passport.PinTan.checkcert", "1");
        props.setProperty("log.loglevel.default", "4");
        // hbci4j 4.x: per-thread client so concurrent eXist requests do not share
        // a half-torn-down ResourceBundle (NPE in HBCI4JavaClient.tr).
        HBCIUtils.initThread(props, new MyHBCICallback());
        hbciThreadInitialized = true;
    }

    private void stopHbciThread() {
        if (hbciThreadInitialized) {
            try {
                HBCIUtils.doneThread();
            } catch (Exception ignored) {
            }
            hbciThreadInitialized = false;
        }
        if (previousContextClassLoader != null) {
            Thread.currentThread().setContextClassLoader(previousContextClassLoader);
            previousContextClassLoader = null;
        }
    }

    /**
     * getHBCIActivity
     * 
     * @param args
     * @throws Exception
     */
    /**
     * DKB/UPD liefert Konto oft ohne BIC/IBAN; KUmsZeit verlangt my.bic.
     * Stammdaten aus der Docman-Konfiguration nachziehen.
     */
    private void enrichKontoFromConfig(Konto k) {
        if (k == null) {
            return;
        }
        if ((k.bic == null || k.bic.trim().length() == 0) && Bic != null && Bic.trim().length() > 0) {
            k.bic = Bic.trim();
        }
        if ((k.iban == null || k.iban.trim().length() == 0) && Iban != null && Iban.trim().length() > 0) {
            k.iban = Iban.trim().replace(" ", "");
        }
        if ((k.blz == null || k.blz.trim().length() == 0) && Blz != null) {
            k.blz = Blz.toString();
        }
        if ((k.country == null || k.country.trim().length() == 0) && Country != null && Country.trim().length() > 0) {
            k.country = Country.trim();
        }
    }

    public String getTransactions(Date StartDate, Date EndDate) throws Exception {
        StringBuilder sb = new StringBuilder();

        try {
            if (konto != null) {
                enrichKontoFromConfig(konto);
                System.err.println("Konto: " + konto + " bic=" + konto.bic + " iban=" + konto.iban);

                // Saldo ist optional: DKB u. a. lehnen HKSAL/Saldo8 im Dialog ab
                // („Fehler beim Hinzufügen des Auftrages Saldo8“), Umsätze gehen trotzdem.
                HBCIJob saldoJob = null;
                try {
                    saldoJob = handle.newJob("SaldoReq");
                    saldoJob.setParam("my", konto);
                    saldoJob.addToQueue();
                } catch (Exception saldoEx) {
                    System.err.println("SaldoReq uebersprungen: " + causeChain(saldoEx));
                    if (messageHandler != null) {
                        messageHandler.sendMessage("SaldoReq uebersprungen: " + rootMessage(saldoEx));
                    }
                    saldoJob = null;
                }

                HBCIJob umsatzJob = handle.newJob("KUmsAll");
                umsatzJob.setParam("my", konto);
                umsatzJob.setParam("startdate", StartDate);
                umsatzJob.setParam("enddate", EndDate);
                umsatzJob.addToQueue();

                HBCIExecStatus status = handle.execute();

                if (!status.isOK())
                    return error(passport, handle, status.toString());

                Value saldo = null;
                if (saldoJob != null) {
                    try {
                        GVRSaldoReq saldoResult = (GVRSaldoReq) saldoJob.getJobResult();
                        if (saldoResult.isOK() && saldoResult.getEntries() != null
                                && saldoResult.getEntries().length > 0
                                && saldoResult.getEntries()[0].ready != null) {
                            saldo = saldoResult.getEntries()[0].ready.value;
                        } else if (!saldoResult.isOK()) {
                            System.err.println("SaldoReq Ergebnis nicht OK, fahre mit Umsaetzen fort: "
                                    + saldoResult.toString());
                        }
                    } catch (Exception saldoResEx) {
                        System.err.println("SaldoReq Auswertung fehlgeschlagen: " + causeChain(saldoResEx));
                    }
                }

                GVRKUms result = (GVRKUms) umsatzJob.getJobResult();

                if (result.isOK())
                    sb = createUmsatzReport(passport, konto, saldo, result);
                else
                    return error(passport, handle, result.toString());

            } /* konto given */
        } catch (ScaRequiredException sca) {
            throw sca;
        } catch (Exception e) {
            sb.append(causeChain(e));
            close();
        } finally {

        }

        return sb.toString();
    }

  private StringBuilder createUmsatzReport (HBCIPassport passport, Konto konto, Value saldo, GVRKUms result) {
    StringBuilder sb = new StringBuilder();

    sb.append("<BankAccount");
    sb.append(" limit=\"" + stringValue(konto.limit) + "\"");
    sb.append(" accountType=\"" + stringValue(konto.acctype) + "\"");
    if (saldo != null) {
        String saldoAmount = formatSaldoAmount(saldo);
        if (saldoAmount.length() > 0) {
            sb.append(" saldoAmount=\"" + attr(saldoAmount) + "\"");
        }
    }
    sb.append(">");
 
    sb.append("<BankAccountDetail>");
    sb.append("<BankName>" + passport.getInstName() + "</BankName>");
    sb.append("<AccountName/>");
    sb.append("<AccountNick/>");
    sb.append("<KTNR>" + stringValue(konto.number) + stringValue(konto.subnumber) + "</KTNR>");
    sb.append("<BLZ>" + stringValue(konto.blz) + "</BLZ>"); 
    sb.append("<IBAN>" + stringValue(konto.iban) + "</IBAN>");
    sb.append("<BIC>" + stringValue(konto.bic) + "</BIC>");
    sb.append("<CustomerID>" + stringValue(konto.customerid) + "</CustomerID>");
    sb.append("<CustomerName>" + stringValue(konto.name) + stringValue(konto.name2) + "</CustomerName>");
    sb.append("<Type>" + stringValue(konto.type) + "</Type>");
    sb.append("<CurrencyUnit>" + stringValue(konto.curr) + "</CurrencyUnit>");
    sb.append("</BankAccountDetail>");

    sb.append("<BusinessUCs>");
    for (String gv : (List<String>) konto.allowedGVs) {
      sb.append("<UC key=\"" + stringValue(gv) + "\"");
      if (bucMap.get(gv) != null)
        sb.append(" desc=\"" + stringValue(bucMap.get(gv)) + "\"");
      sb.append("/>");
    }
    sb.append("</BusinessUCs>");

    //sb.append("<DEBUG>" + result.getDataPerDay() + "</DEBUG>");


    // Alle Umsatzbuchungen ausgeben
    List<UmsLine> buchungen = result.getFlatData();

    sb.append("<Accountings");
    if (buchungen != null && buchungen.get(0) != null && buchungen.get(0).saldo != null && buchungen.get(0).saldo.value != null && buchungen.get(0).value != null) {
        String amount = String.valueOf(buchungen.get(0).saldo.value.getLongValue() - buchungen.get(0).value.getLongValue());
        if (amount != null)
            sb.append(" saldoInitAmount=\"" + amount.substring(0,amount.length()-2) + "." + amount.substring(amount.length()-2) + "\"");
    }
    sb.append(">");

    for (UmsLine buchung : buchungen) {

        /**
         * Liste von Strings mit den Verwendungszweckzeilen. Nur wenn
         * <code>gvcode!=999</code>! (siehe auch <code>additional</code> und
         * <code>gvcode</code>)
         */
        List<String> verwendungszweck = buchung.usage;

        if (false) {
            sb.append("<DEBUG_USAGE>" + buchung.toString());
            List<String> zweck = buchung.usage;
            if (zweck != null && zweck.size() > 0) {
              for (int i = 0; i < zweck.size(); i++) {
                  sb.append(zweck);
              }
            }    
            sb.append("</DEBUG_USAGE>");
        }

        sb.append("<Accounting origin=\"FinTS\"");

        if (buchung.id != null) {
            sb.append(" oid=\"" + stringValue(buchung.id) + "\"");
        }

        if (buchung.saldo != null) {
            sb.append(" saldoTimestamp=\"" + isoDateTimeFormat.format(buchung.saldo.timestamp) + "\"");
            sb.append(" saldoAmount=\"" + monetaryValue(buchung.saldo.value) + "\"");
        }
        sb.append(" isStorno=\"" + buchung.isStorno + "\"");
        sb.append(" isSepa=\"" + buchung.isSepa + "\"");
        sb.append(" isCamt=\"" + buchung.isCamt + "\"");
        sb.append(">");
        
//System.out.println("DEBUG '" + stringValue + "'");

        /* Art der Buchung */ 
        sb.append("<SalesType key=\"" + stringValue(buchung.gvcode) + "\">"+ stringValue(gvcMap.get(buchung.gvcode)) + "</SalesType>");

        /* Purpose-Code der Buchung */ 
        if (buchung.purposecode != null)
            sb.append("<PurposeCode>" + isoDateFormat.format(buchung.purposecode) + "</PurposeCode>");

        /* Buchungsdatum */
        sb.append("<BookingDate>" + isoDateFormat.format(buchung.bdate) + "</BookingDate>");

        /* Datum der Wertstellung */
        sb.append("<ValueDate>" + isoDateFormat.format(buchung.valuta) + "</ValueDate>");


        /*  SEPA Verwendungszweck: 
        IBAN+ SEPA IBAN Auftraggeber
        BIC+ SEPA BIC Auftraggeber
        EREF+ SEPA End to End-Referenz      (für Überweisung)
        KREF+ oder CREF + Kundenreferenz Customer Reference
        MREF+ SEPA Mandatsreferenz          (für Lastschrift)
        CRED+ SEPA Creditor Identifier      (für Lastschrift)
        DEBT+ Originator Identifier
        ABWA+ Abweichender SEPA Auftraggeber
        ABWE+ Abweichender SEPA Empfänger
        BREF+ Bankreferenz, Instruction ID
        RREF+ Retourenreferenz
        SVWZ+ SEPA Verwendungszweck
        COAM+ Zinskompensationsbetrag
        OAMT+ Ursprünglicher Umsatzbetrag
        */

        /* EndToEndReferenz (EREF+) - nur bei SEPA Überweisung */
        if (buchung.endToEndId != null && buchung.endToEndId != "") 
            sb.append("<EndToEndRef>" + stringValue(buchung.endToEndId) + "</EndToEndRef>");
        else  {
            String valueEREF = sepaUsageValue(verwendungszweck, "EREF");
            if (valueEREF != null)
                sb.append("<EndToEndRef type=\"EREF\">" + valueEREF + "</EndToEndRef>");
        }

        /* Kundenreferenz (CREF+) */
        if (buchung.customerref != null && buchung.customerref != "") {
            sb.append("<CustomerRef>" + stringValue(buchung.customerref) + "</CustomerRef>");
            // workaround for hbci4java bug: Remove "KREF+NOTPROVIDED"
            if (verwendungszweck != null && verwendungszweck.size() > 0) {
                for (int i = 0; i < verwendungszweck.size(); i++) {
                    if ("KREF+NOTPROVIDED".equals(stringValue(verwendungszweck.get(i)))) {
                        verwendungszweck.remove(i);
                    }
                }
            }
        }
        else  {
            String valueKREF = sepaUsageValue(verwendungszweck, "KREF");
            if (valueKREF != null) {
                sb.append("<CustomerRef type=\"KREF\">" + valueKREF + "</CustomerRef>");
            }
            else {
                String valueCREF = sepaUsageValue(verwendungszweck, "CREF");
                if (valueCREF != null)
                    sb.append("<CustomerRef type=\"CREF\">" + valueCREF + "</CustomerRef>");
            }
        }
        
        /* Mandatsreferenznummer (MREF+) - nur bei Bankeinzug */
        if (buchung.instref != null && buchung.instref != "") 
            sb.append("<MandantRef>" + stringValue(buchung.instref) + "</MandantRef>");
        else {
            String valueMREF = sepaUsageValue(verwendungszweck, "MREF");
            if (valueMREF != null)
                sb.append("<MandantRef type=\"MREF\">" + valueMREF + "</MandantRef>");
        }

        /* CreditorID (CRED+) - nur bei Bankeinzug */
        String valueCRED = sepaUsageValue(verwendungszweck, "CRED");
        if (valueCRED != null)
            sb.append("<CreditorID type=\"CRED\">" + valueCRED + "</CreditorID>");      

        /** Ursprünglicher Betrag (bei ausländischen Buchungen; optional) (OAMT) */
        if (buchung.orig_value != null)
            sb.append("<OriginalAmount>" + stringValue(buchung.orig_value) + "</OriginalAmount>");
        else {
            String valueOAMT = sepaUsageValue(verwendungszweck, "OAMT");
            if (valueOAMT != null)
                sb.append("<OriginalAmount type=\"OAMT\">" + valueOAMT + "</OriginalAmount>");
        }

        /** Betrag für Gebühren des Geldverkehrs (optional) */
        if (buchung.charge_value != null)
            sb.append("<ExternalCosts>" + stringValue(buchung.charge_value) + "</ExternalCosts>");


        /* Gebuchter Betrag */
        if (buchung.value != null) {
            if ((buchung.value.getLongValue() <= 0) || (buchung.value.getLongValue() > 0 && buchung.isStorno)) {
                sb.append("<Amount type=\"DEBIT\">" + monetaryValue(buchung.value) + "</Amount>");
                sb.append("<CurrencyUnit>" + stringValue(buchung.value.getCurr()) + "</CurrencyUnit>");
            }
            else {
                sb.append("<Amount type=\"CREDIT\">" + monetaryValue(buchung.value) + "</Amount>");
                sb.append("<CurrencyUnit>" + stringValue(buchung.value.getCurr()) + "</CurrencyUnit>");
            }
        }


        /* DivergentRecepient / Abweichender SEPA Auftraggeber*/
        String valueABWA = sepaUsageValue(verwendungszweck, "ABWA");
        if (valueABWA != null)
            sb.append("<DivergentRecepient type=\"ABWA\">" + valueABWA + "</DivergentRecepient>"); 

        /*
        * Art der Buchung (bankinterner Code). Nur wenn hier ein Wert ungleich
        * <code>999</code> drinsteht, enthalten die Attribute <code>text</code>,
        * <code>primanota</code>, <code>usage</code>, <code>other</code> und
        * <code>addkey</code> sinnvolle Werte. Andernfalls sind all diese Informationen
        * möglicherweise im Feld <code>additional</code> enthalten, allerdings in einem
        * nicht definierten Format (siehe auch <code>additional</code>).
        */      
        if (buchung.gvcode != "999") {
                 /**
             * <p>
             * Wenn die Zusatzinformationen aber ausgewertet werden können (und
             * <code>gvcode!=999</code>), sind die Felder <code>text</code>, 
             * <code>primanota</code>, <code>usage</code>, <code>other</code> 
             * und <code>addkey</code> gefüllt und enthalten die entsprechenden Werte
             * </p>
             */

        
            /**
             * Gegenkonto der Buchung (optional). Nur wenn <code>gvcode!=999</code>! (siehe
             * auch <code>additional</code> und <code>gvcode</code>)
             */
            if (buchung.other != null) {
                sb.append("<Recipient>" + stringValue(buchung.other.name) + stringValue(buchung.other.name2) + "</Recipient>");
                sb.append("<IBAN>");
                    if (buchung.other.iban != null)
                        sb.append(stringValue(buchung.other.iban));
                    else if (buchung.other.number != null) {
                        sb.append(stringValue(buchung.other.number));
                        if (buchung.other.subnumber != null)
                            sb.append(stringValue(buchung.other.subnumber));
                    }
                sb.append("</IBAN>");
                sb.append("<BIC>");
                    if (buchung.other.bic != null)
                        sb.append(stringValue(buchung.other.bic));
                    else if (buchung.other.blz != null)
                        sb.append(stringValue(buchung.other.blz));
                sb.append("</BIC>");
            } 
           

            /* Verwendungszweck */
            String valueSVWZ = sepaUsageValue(verwendungszweck, "SVWZ");
            if (valueSVWZ != null) {
                sb.append("<PaymentDetail type=\"SVWZ\">" + valueSVWZ + "</PaymentDetail>");
            } else {
                sb.append("<PaymentDetail/>");
            }

            /**
             * Liste von Strings mit den verbliebenen Verwendungszweckzeilen. Nur wenn
             * <code>gvcode!=999</code>! (siehe auch <code>additional</code> und
             * <code>gvcode</code>)
             */

            if (verwendungszweck != null && verwendungszweck.size() > 0) {
                sb.append("<Usage>");
                for (int i = 0; i < verwendungszweck.size(); i++) {
                    // alle verbliebenen Zeilen mit Verwendungszweck ausgeben (siehe u. a. CreditorID)) 
                    sb.append(stringValue(verwendungszweck.get(i)));
                    // Leerzeichen einfügen??
                }
                sb.append("</Usage>");
            }
            else {
                sb.append("<Usage/>");
            }

            /**
             * Beschreibung der Art der Buchung (optional). Nur wenn
             * <code>gvcode!=999</code>! (siehe auch <code>additional</code> und
             * <code>gvcode</code>)
             */
            if (buchung.text != null)
                sb.append("<Text>" + stringValue(buchung.text) + "</Text>");

            /**
             * Primanotakennzeichen (optional). Nur wenn <code>gvcode!=999</code>! (siehe
             * auch <code>additional</code> und <code>gvcode</code>)
             */
            if (buchung.primanota != null)
                sb.append("<Primanota>" + stringValue(buchung.primanota) + "</Primanota>");

            /**
             * Erweiterte Informationen zur Art der Buchung (bankintern, optional). Nur wenn
             * <code>gvcode!=999</code>! (siehe auch <code>additional</code> und
             * <code>gvcode</code>)
             */
            if (buchung.addkey != null)
                sb.append("<AddKey>" + stringValue(buchung.addkey) + "</AddKey>");
   
        } /* BVC != 999 */

        
        /**
         * <p>
         * Zusatzinformationen im Rohformat. Wenn Zusatzinformationen zu dieser
         * Transaktion in einem unbekannten Format vorliegen, dann enthält dieser String
         * diese Daten (u.U. ist dieser String leer, aber nicht <code>null</code>). Das
         * ist genau dann der Fall, wenn der Wert von <code>gvcode</code> gleich
         * <code>999</code> ist.
         *
         * Wenn die Zusatzinformationen aber ausgewertet werden können (und
         * <code>gvcode!=999</code>), so ist dieser String <code>null</code>.
         * </p>
         */ 
        if (buchung.additional != null && buchung.additional != "") {
            sb.append("<Additional> " + stringValue(buchung.additional) + "</Additional>");
        }

        /* cleanup to free memory */
        //buchungen.remove(buchung);
        //buchung = null;

        sb.append("</Accounting>");
    }

    // Ausgeben der Umsatz-Zeile
    sb.append("</Accountings>");

    // Alle vorgemerkten Buchungen
    // List<UmsLine> buchungen = result.getFlatDataUnbooked();
    // for (UmsLine buchung : buchungen) {
    // buchung.valuta
    // }

    sb.append("</BankAccount>");

    return sb;
  }


    /*
    *
    *  SEPA Banküberweisung
    *  RecipientBlz, RecipientKtnr, RecipientName, Date, CurrencyAmount, CurrencyUnit, VerwendungszweckZeile1, VerwendungszweckZeile2
    *  https://github.com/willuhn/hbci4java/blob/master/src/org/kapott/hbci/GV/GVUebSEPA.java
    *  https://github.com/willuhn/hbci4java/blob/master/test/hbci4java/sepa/TestPainGen.java
    *
    */
    public String arangeBankTransfer(String RecipientCountry, String RecipientBic, String RecipientIban, String RecipientName, Date Date, double CurrencyAmount, String CurrencyUnit, String UsageText) {
      try {
        HBCIJob job = handle.newJob("UebSEPA"); //Ueb

        Konto kontoSrc = new Konto();

        kontoSrc.name = this.CustomerID;
        kontoSrc.iban = this.Iban;
        kontoSrc.bic = this.Bic;
        kontoSrc.country = this.Country;

        job.setParam("src", kontoSrc);
        //job.setParam("src.bic", stringValue(kontoSrc.bic));
        //job.setParam("src.iban", stringValue(kontoSrc.iban));
        //job.setParam("src.name", stringValue(kontoSrc.name));

        Konto kontoDst = new Konto();
        kontoDst.name = RecipientName;
        kontoDst.iban = RecipientIban;
        kontoDst.bic = RecipientBic;
        kontoDst.country = RecipientCountry;
        //kontoDst.bic = payment.getReceiverBic();
        //job.setParam("dst", i, dst);

        job.setParam("dst", kontoDst);
        //job.setParam("dst.bic", "");
        //job.setParam("dst.iban", RecipientIban);
        //job.setParam("dst.name", RecipientName);

        //job.setParam("btg", new Value(100, "EUR"));
        job.setParam("btg", new Value(CurrencyAmount, CurrencyUnit));
        //job.setParam("btg.value", ""+CurrencyAmount);
        //job.setParam("btg.curr", CurrencyUnit);


        job.setParam("usage", UsageText);
        //job.setParam("usage.usage", Verwendungszweck);
        //job.setParam("usage.usage_2", "Verwendungszweck2");
        //job.setParam("key", job.getJobRestrictions().getProperty("key"));

        //Date
        //DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd");  
		//dtf.format(Date)

        //job.setParam("sepaid", "abcde");  //getPainMessageId()
        //job.setParam("pmtinfid", "fghij");  //getPainMessageId()
        //job.setParam("endtoendid", "fghij");  //ENDTOEND_ID_NOTPROVIDED
        
        //System.out.println("DEBUG: btg.value: " + job.getBigDecimalValue("btg.value"));

        System.out.println("DEBUG: getJobParameterNames: " + job.getJobParameterNames());
        System.out.println("DEBUG: getLowlevelParams: " + job.getLowlevelParams());
        System.out.println("DEBUG: getJobResultNames: " + job.getJobResultNames() );
        System.out.println("DEBUG: getJobRestrictions: " + job. getJobRestrictions());

        job.addToQueue();

System.out.println("DEBUG Job:" + job);

        // Alle Auftraege aus der Liste ausfuehren.
        HBCIExecStatus status = handle.execute();

        // Pruefen, ob die Kommunikation mit der Bank grundsaetzlich geklappt hat
        if (!status.isOK())
            return error(passport, handle, status.toString());

        // Status aller mit execute() ausgeführten Dialoge (können mehrere
        // sein, wenn z.B. verschiedene Kunden-IDs für einzelne Jobs verwendet
        // werden sollen)
System.out.println("DEBUG Status:" + status);

        // Status eines konkreten Jobs
System.out.println("DEBUG: Jobstatus:" + job.getJobResult().getJobStatus());

        String jobStatus = "" + job.getJobResult().getJobStatus();
        boolean ok = status.isOK() && job.getJobResult().isOK();
        return "<TransferResult ok=\"" + ok + "\"><Status>" + stringValue(jobStatus)
                + "</Status><ExecStatus>" + stringValue(status.toString()) + "</ExecStatus></TransferResult>";
      } catch (ScaRequiredException sca) {
        throw sca;
      } catch (Exception e) {
        return "<TransferResult ok=\"false\"><Error>" + stringValue(e.toString()) + "</Error></TransferResult>";
      }
    }

    /**
     * SEPA-Lastschrift (LastSEPA / HKDSE).
     */
    public String arangeDirectDebit(String DebtorCountry, String DebtorBic, String DebtorIban, String DebtorName,
            Date Date, double CurrencyAmount, String CurrencyUnit, String UsageText,
            String MandateId, Date MandateDate, String CreditorId) {
        try {
            HBCIJob job = handle.newJob("LastSEPA");
            Konto kontoSrc = new Konto();
            kontoSrc.name = this.CustomerID;
            kontoSrc.iban = this.Iban;
            kontoSrc.bic = this.Bic;
            kontoSrc.country = this.Country;
            job.setParam("src", kontoSrc);

            Konto kontoDst = new Konto();
            kontoDst.name = DebtorName;
            kontoDst.iban = DebtorIban;
            kontoDst.bic = DebtorBic;
            kontoDst.country = DebtorCountry;
            job.setParam("dst", kontoDst);
            job.setParam("btg", new Value(CurrencyAmount, CurrencyUnit));
            job.setParam("usage", UsageText);
            if (MandateId != null && MandateId.trim().length() > 0) {
                job.setParam("mandateid", MandateId);
            }
            if (MandateDate != null) {
                job.setParam("manddateofsig", MandateDate);
            }
            if (CreditorId != null && CreditorId.trim().length() > 0) {
                job.setParam("creditorid", CreditorId);
            }
            job.addToQueue();
            HBCIExecStatus status = handle.execute();
            if (!status.isOK()) {
                return error(passport, handle, status.toString());
            }
            boolean ok = status.isOK() && job.getJobResult().isOK();
            return "<TransferResult ok=\"" + ok + "\" type=\"LastSEPA\"><Status>"
                    + stringValue("" + job.getJobResult().getJobStatus())
                    + "</Status><ExecStatus>" + stringValue(status.toString()) + "</ExecStatus></TransferResult>";
        } catch (ScaRequiredException sca) {
            throw sca;
        } catch (Exception e) {
            return "<TransferResult ok=\"false\" type=\"LastSEPA\"><Error>" + stringValue(e.toString())
                    + "</Error></TransferResult>";
        }
    }

    /**
     * Interner SEPA-Übertrag (UmbSEPA / HKCUM) auf ein Referenz-/Eigenkonto.
     */
    public String arangeInternalTransfer(String DestCountry, String DestBic, String DestIban, String DestName,
            Date Date, double CurrencyAmount, String CurrencyUnit, String UsageText) {
        try {
            HBCIJob job;
            try {
                job = handle.newJob("UmbSEPA");
            } catch (Exception noUmb) {
                job = handle.newJob("UebSEPA");
            }
            Konto kontoSrc = new Konto();
            kontoSrc.name = this.CustomerID;
            kontoSrc.iban = this.Iban;
            kontoSrc.bic = this.Bic;
            kontoSrc.country = this.Country;
            job.setParam("src", kontoSrc);

            Konto kontoDst = new Konto();
            kontoDst.name = DestName;
            kontoDst.iban = DestIban;
            kontoDst.bic = DestBic;
            kontoDst.country = DestCountry != null ? DestCountry : "DE";
            job.setParam("dst", kontoDst);
            job.setParam("btg", new Value(CurrencyAmount, CurrencyUnit));
            job.setParam("usage", UsageText);
            job.addToQueue();
            HBCIExecStatus status = handle.execute();
            if (!status.isOK()) {
                return error(passport, handle, status.toString());
            }
            boolean ok = status.isOK() && job.getJobResult().isOK();
            return "<TransferResult ok=\"" + ok + "\" type=\"UmbSEPA\"><Status>"
                    + stringValue("" + job.getJobResult().getJobStatus())
                    + "</Status><ExecStatus>" + stringValue(status.toString()) + "</ExecStatus></TransferResult>";
        } catch (ScaRequiredException sca) {
            throw sca;
        } catch (Exception e) {
            return "<TransferResult ok=\"false\" type=\"UmbSEPA\"><Error>" + stringValue(e.toString())
                    + "</Error></TransferResult>";
        }
    }

    /*
    *
    *  SEPA Bank Multi-Lastschrift
    */
    public void sepaBankMultiLast() {
        /*
        HBCIJob job = handle.newJob("MultiLastSEPA");

        job.setParam("src", konto);
        job.setParam("sepaid", sepaid);

        for (int ix = 0; ix < transactions.size(); ix++) {
            Transaction tr = transactions.get(ix);

            job.setParam("dst.bic"       , ix, tr.getBankCode());
            job.setParam("dst.iban"      , ix, tr.getAccountNumber());
            job.setParam("dst.name"      , ix, tr.getAccountOwner());
            job.setParam("btg.value"     , ix, tr.getValue());
            job.setParam("btg.curr"      , ix, "EUR");
            job.setParam("usage"         , ix, tr.getUsage());
            job.setParam("mandateid"     , ix, tr.getMandateId());
            job.setParam("manddateofsig" , ix, tr.getMandateDate());
            job.setParam("amendmandindic", ix, tr.getMandateAmend());
            job.setParam("endtoendid"    , ix, tr.getEndToEndId());
            job.setParam("creditorid"    , ix, tr.getCreditorId());
        }

        HBCIExecStatus status = handle.execute();
        */
    }

    /*
    *
    *   Ermittelt den Text zu einem SEPA Code
    */
    private String sepaUsageValue(List<String> verwendungszweck, String usageCode) {
        String value = null;

        int zeile = 0;
        if (verwendungszweck != null && verwendungszweck.size() > 0) {
            for (int i = 0; i < verwendungszweck.size(); i++) {
                String VzZeile = stringValue(verwendungszweck.get(i));
                if (VzZeile != null) {
                    // ERSTE Zeile des Verwenugszweck
                    if (VzZeile.matches("^"+usageCode+"\\+.*")) {
                        zeile = 1;
                        value = stringValue(VzZeile.substring(5));
                        // diese Zeile aus der Liste Verwendungszweck löschen
                        verwendungszweck.remove(i);
                        i--; // da die aktuelle Zeile gelöscht wurde...
                    }
                    // ALLE Zeilen NACH ^SVWZ+ gehören auch zum Verwendungszweck
                    else if (zeile != 0) {
                        if (VzZeile.matches("^[A-Z]{4}\\+[^\\u0020].*")) { // ... außer es handelt sich um einen neuen Steuercode
                            zeile = 0;
                            return value;
                        }
                        else {
                            zeile += 1;
                            value += stringValue(VzZeile);
                            // diese Zeile aus der Liste Verwendungszweck löschen
                            verwendungszweck.remove(i);
                            i--; // da die aktuelle Zeile gelöscht wurde...
                        }
                    }
                }
            }
        }
        return value;
    }


    /**
     * Erstellen eines eindeutigen Schlüssel für jeden Buchungssatz (NOT USED)
     * @param accounting
     * @return md5 hash für den Buchungssatz (Kalkulation kann erst auf dem XML erfolgen)
     */
    private static String createAccountingID (String accounting) {

        String stringHashbase = "";
        // BankAccount.IBAN 
        // Geschaeftsvorgang Code SalesType/@key
        // ValueDate
        // Amount
        // @saldoAmount
        // CurrencyUnit
        // CustomerRef[text()!='NONREF']
        // EndToEndID[text()!='NOTPROVIDED']
        // MandantRef
        // CreditorI
        // Recepient
        // IBAN
        // BIC
        // normalize-space(PaymentDetails/PaymentDetail)
        // dayCounter (wie viele Buchungen gab es bereits an diesem Tag)
        
        MessageDigest digest = null;
		try {
                digest = MessageDigest.getInstance("MD5");
                digest.update(stringHashbase.getBytes());	
            } 
            catch (NoSuchAlgorithmException e1) 
            {}

            byte[] md5sum = digest.digest();
            BigInteger bigInt = new BigInteger(1, md5sum);
			
        return "PAY" + bigInt.toString(16);
    } 


    /** 
     * Gibt den reinen Wert eines Value Feldes aua
     */
    private static String monetaryValue (Value value) {
        if (value != null) {
            String amount = String.valueOf(value.getLongValue());

            if (amount == null)
                return "";
            else if (amount.length() == 0)
                return "";
            else if (amount.length() == 1)
               return "0.0" + amount;
            else if (amount.length() == 2 && value.getLongValue() >= 0)
               return "0." + amount;
            else if (amount.length() == 2 && value.getLongValue() < 0)
                return "-0.0" + amount.substring(1);
                else if (amount.length() == 3 && value.getLongValue() < 0)
                return "-0." + amount.substring(1);
            else 
                return amount.substring(0,amount.length()-2) + "." + amount.substring(amount.length()-2);
        }

        return "";
    }


    /** Raw string without XML escaping (account matching). */
    private static String stringValueRaw(Object value) {
        if (value == null)
            return "";
        String s = value.toString();
        if (s == null || "null".equals(s))
            return "";
        return s;
    }

    /** Strip leading zeros so "0176982700" and "176982700" match. */
    private static String normalizeAccountNumber(String value) {
        if (value == null)
            return "";
        String digits = value.trim().replaceAll("[^0-9]", "");
        if (digits.isEmpty())
            return "";
        String stripped = digits.replaceFirst("^0+(?!$)", "");
        return stripped.isEmpty() ? "0" : stripped;
    }

    private static boolean accountNumbersMatch(String configured, String candidate) {
        if (configured == null || candidate == null)
            return false;
        String a = configured.trim();
        String b = candidate.trim();
        if (a.equals(b))
            return true;
        return normalizeAccountNumber(a).equals(normalizeAccountNumber(b));
    }

    /** 
     * Gibt den String eines Wertes aus (ohne NULL)
     * alle XML Zeichnen werden escaped
     */
    private static String stringValue(Object value) {
        if (value == null)
            return "";

        String stringValue = value.toString();
        if (stringValue == null)
            return "";

        if (stringValue.equals("null"))
            return "";

        return stringValue.replace("<", "&lt;").replace(">", "&gt;").replace("&", "&amp;").replace("\"", "&quot;")
                .replace("\'", "&apos;");
    }


    /**
     * Opens the passport path for this bank login. Never deletes or substitutes another file.
     */
    private File resolvePassportFile() {
        File chosen = new File(PassportURL).getAbsoluteFile();
        this.PassportURL = chosen.getAbsolutePath();
        StringBuilder note = new StringBuilder();
        note.append("PASSPORT ").append(chosen.getAbsolutePath());
        if (chosen.isFile()) {
            note.append(" exists, ").append(chosen.length()).append(" bytes");
            snapshotPassport(chosen);
        } else {
            note.append(" missing, new file");
        }
        if (messageHandler != null) {
            messageHandler.sendMessage(note.toString());
        }
        System.out.println("### " + note);
        return chosen;
    }

    /**
     * Opens a PinTan passport. Does not delete an existing .dat file.
     * Unwraps SCA_REQUIRED that hbci4j wraps as "kann kein Passport des Typs PinTan instanziieren".
     */
    private HBCIPassport openPinTanPassport(File passportFile) throws Exception {
        try {
            return AbstractHBCIPassport.getInstance();
        } catch (Exception first) {
            ScaRequiredException sca = findSca(first);
            if (sca != null) {
                throw sca;
            }
            throw new HBCI_Exception(
                    "kann kein Passport des Typs PinTan instanziieren (" + passportFile.getAbsolutePath()
                            + ", exists=" + passportFile.exists()
                            + ", bytes=" + (passportFile.isFile() ? passportFile.length() : 0)
                            + "): " + rootMessage(first),
                    first);
        }
    }

    private static ScaRequiredException findSca(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof ScaRequiredException) {
                return (ScaRequiredException) cur;
            }
            Throwable next = cur.getCause();
            if (next == cur) {
                break;
            }
            cur = next;
        }
        return null;
    }

    private static String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.toString();
    }

    private static String causeChain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth++ < 10) {
            if (sb.length() > 0) {
                sb.append(" | cause: ");
            }
            sb.append(cur.toString());
            if (cur instanceof org.kapott.hbci.exceptions.ProcessException) {
                try {
                    org.kapott.hbci.status.HBCIMsgStatus st =
                            ((org.kapott.hbci.exceptions.ProcessException) cur).getMsgStatus();
                    if (st != null) {
                        String err = st.getErrorString();
                        if (err != null && err.trim().length() > 0) {
                            sb.append(" [").append(err.trim()).append("]");
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            Throwable next = cur.getCause();
            if (next == null || next == cur) {
                break;
            }
            cur = next;
        }
        return sb.toString();
    }

    /**
     * Beendet das Programm mit der angegebenen Fehler-Meldung.
     * 
     * @param msg die Meldung.
     */
    private static String error(HBCIPassport passport, HBCIHandler handle, String msg) {
        // Sicherstellen, dass sowohl Passport als auch Handle auch bei einem Fehler
        // immer geschlossen werden
        if (handle != null)
            handle.close();

        if (passport != null)
            passport.close();

        System.err.println(msg);
        return "<Error>" + msg + "</Error>";
    }

    /**
     * Ueber diesen Callback kommuniziert HBCI4Java mit dem Benutzer und fragt die
     * benoetigten Informationen wie Benutzerkennung, PIN usw. ab.
     */
    private class MyHBCICallback extends AbstractHBCICallback {
        /** Start der laufenden Bank-App-Freigabe. 0 = keine. */
        private long decoupledSince = 0L;
        private long decoupledLastNotice = 0L;

        /**
         * @see org.kapott.hbci.callback.HBCICallback#log(java.lang.String, int,
         *      java.util.Date, java.lang.StackTraceElement)
         */
        @Override
        public void log(String msg, int level, Date date, StackTraceElement trace) {
            // Ausgabe von Log-Meldungen bei Bedarf
            // System.out.println(msg);
        }

        /**
         * @see org.kapott.hbci.callback.HBCICallback#callback(org.kapott.hbci.passport.HBCIPassport,
         *      int, java.lang.String, int, java.lang.StringBuffer)
         */
        @Override
        public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
            java.io.Console console = System.console();

            // Diese Funktion ist wichtig. Ueber die fragt HBCI4Java die benoetigten Daten
            // von uns ab.
            switch (reason) {
                // Mit dem Passwort verschluesselt HBCI4Java die Passport-Datei.
                // Wir nehmen hier der Einfachheit halber direkt die PIN. In der Praxis
                // sollte hier aber ein staerkeres Passwort genutzt werden.
                // Die Ergebnis-Daten muessen in dem StringBuffer "retData" platziert werden.
                case NEED_PASSPHRASE_LOAD:
                    // when keyfile is been loaded
                    messageHandler.sendMessage("NEED_PASSPHRASE_LOAD");
                    if (Secret == null)
                        Secret = messageHandler.readMessage();
                    messageHandler.sendMessage("PASSPHRASE_LOAD = " + "****"); // + Secret
                    retData.replace(0, retData.length(), Secret);
                    break;

                case NEED_PASSPHRASE_SAVE:
                    // when keyfile is been created
                    messageHandler.sendMessage("NEED_PASSPHRASE_SAVE");
                    if (Secret == null)
                        Secret = messageHandler.readMessage(); 
                    messageHandler.sendMessage("PASSPHRASE_SAVE = " + "****"); // + Secret
                    retData.replace(0, retData.length(), Secret);
                    break;

                // PIN wird benoetigt
                case NEED_PT_PIN:
                    messageHandler.sendMessage("NEED_PT_PIN");
                    // retData.replace(0,retData.length(),PIN);
                    if (Pin == null)
                        Pin = messageHandler.readMessage();
                    messageHandler.sendMessage("PT_PIN = " + "****"); // + Pin
                    retData.replace(0, retData.length(), Pin);
                    break;

                // BLZ wird benoetigt
                case NEED_BLZ:
                    messageHandler.sendMessage("NEED_BLZ");
                    if (Blz == null)
                        Blz = messageHandler.readMessage(); 
                    messageHandler.sendMessage("BLZ = " + Blz);
                    retData.replace(0, retData.length(), Blz);
                    break;

                // Die Benutzerkennung (FinTS UserID aus OnlineBanking/Auth/UserID)
                case NEED_USERID:
                    messageHandler.sendMessage("NEED_USERID");
                    System.out.println("###USERID = " + BankUserID);
                    if (BankUserID == null)
                        BankUserID = messageHandler.readMessage();
                    messageHandler.sendMessage("USERID = " + BankUserID);
                    retData.replace(0, retData.length(), BankUserID);
                    break;

                // Die Kundenkennung (FinTS CustomerID aus OnlineBanking/Auth/CustomerID).
                // Darf leer bleiben (z. B. Deutsche Bank) — kein Fallback auf UserID.
                case NEED_CUSTOMERID:
                    messageHandler.sendMessage("NEED_CUSTOMER_ID");
                    // Leer lassen ist erlaubt — kein automatisches Setzen auf UserID.
                    if (CustomerID == null) {
                        CustomerID = "";
                    }
                    messageHandler.sendMessage("CUSTOMER_ID = " + CustomerID);
                    retData.replace(0, retData.length(), CustomerID);
                    break;

                ////////////////////////////////////////////////////////////////////////
                // Die folgenden Callbacks sind nur fuer die Ausfuehrung TAN-pflichtiger
                // Geschaeftsvorfaelle bei der Verwendung des PIN/TAN-Verfahrens noetig.
                // Z.Bsp. beim Versand einer Ueberweisung
                // "NEED_PT_SECMECH" kann jedoch auch bereits vorher auftreten.

                // HBCI4Java benoetigt die TAN per PhotoTAN-Verfahren
                // Liefert die anzuzeigende PhotoTAN-Grafik, die mit der entsprechenden
                // Smartphone-App der Bank fotografiert werden muss, um die TAN
                // zu generieren. Eine Implementierung muss diese Grafik anzeigen
                // sowie ein Eingabefeld fuer die TAN. Der Callback muss dann die vom
                // User eingegebene TAN zurueckliefern (nachdem dieser die Grafik
                // fotografiert und die App ihm die TAN angezeigt hat)
                case NEED_PT_PHOTOTAN:
                    try {
                        String challenge = ChallengeMedia.fromPhoto(retData.toString(), msg);
                        String tan = requestTan(challenge, "photo");
                        messageHandler.sendMessage("PT_PHOTOTAN = ****");
                        retData.replace(0, retData.length(), tan);
                    } catch (ScaRequiredException sca) {
                        throw sca;
                    } catch (Exception e) {
                        messageHandler.sendMessage("HBCI-Exception: " + e.toString());
                        throw new HBCI_Exception(e);
                    }
                    break;

                case NEED_PT_QRTAN:
                    try {
                        String challenge = ChallengeMedia.fromQr(retData.toString(), msg);
                        String tan = requestTan(challenge, "qr");
                        messageHandler.sendMessage("PT_QRTAN = ****");
                        retData.replace(0, retData.length(), tan);
                    } catch (ScaRequiredException sca) {
                        throw sca;
                    } catch (Exception e) {
                        messageHandler.sendMessage("HBCI-Exception: " + e.toString());
                        throw new HBCI_Exception(e);
                    }
                    break;

                // HBCI4Java benoetigt den Code des verwendenden TAN-Verfahren (smsTAN,
                // chipTAN optisch, photoTAN,...)
                // I.d.R. ist das eine dreistellige mit "9" beginnende Ziffer
                case NEED_PT_SECMECH:
                    // Optionen: <code1>:<name1>|<code2>:<name2>|...
                    // Konfigurierten AuthType nur verwenden, wenn die Bank ihn anbietet.
                    String options = retData.toString();
                    messageHandler.sendMessage("NEED_PT_SECMECH - verfuegbar: " + options);
                    String preferred = AuthType != null ? AuthType.toString() : null;
                    String code = pickSecMech(options, preferred);
                    if (code == null || code.length() == 0) {
                        if (isAutoMode() || messageHandler instanceof ConsoleMessageHandler) {
                            throw new HBCI_Exception(
                                    "Kein unterstütztes TAN-Verfahren in: " + options);
                        }
                        code = messageHandler.readMessage();
                    }
                    lastSelectedSecMech = code != null ? code : "";
                    messageHandler.sendMessage("PT_SECMECH = " + code
                            + (preferred != null && preferred.equals(code) ? " (configured)" : " (auto from bank list)"));
                    retData.replace(0, retData.length(), code);
                    break;

                // HBCI4Java benoetigt die TAN per smsTAN/chipTAN/weiteren TAN-Verfahren
                case NEED_PT_TAN: {
                    String flicker = retData.toString();
                    String challenge;
                    String challengeType;
                    if (flicker != null && flicker.length() > 0) {
                        challenge = ChallengeMedia.fromFlicker(flicker, msg);
                        challengeType = "flicker";
                    } else {
                        challenge = ChallengeMedia.fromText(msg == null ? "Bitte TAN eingeben" : msg);
                        challengeType = "text";
                    }
                    String tan = requestTan(challenge, challengeType);
                    messageHandler.sendMessage("PT_TAN = ****");
                    retData.replace(0, retData.length(), tan);
                    break;
                }

                // Beim Verfahren smsTAN ist es moeglich, mehrere Handynummern mit
                // Aliasnamen bei der Bank zu hinterlegen. Auch wenn nur eine Handy-
                // Nummer bei der Bank hinterlegt ist, kann es durchaus passieren,
                // dass die Bank dennoch die Aufforderung zur Auswahl des TAN-Mediums
                // sendet.
                case NEED_PT_TANMEDIA:
                    messageHandler.sendMessage(
                            "NEED_PT_TANMEDIA- Fuer smsTAN wird Alias wird benoetigt: " + msg + " id=" + reason);

                    // Parameter: <name1>|<name2>|... — bei nur einem Medium unverändert lassen.
                    String mediaOptions = retData != null ? retData.toString() : "";
                    String alias;
                    if (mediaOptions.length() == 0 || mediaOptions.indexOf('|') < 0) {
                        alias = mediaOptions;
                    } else if (isAutoMode() || messageHandler instanceof ConsoleMessageHandler) {
                        alias = mediaOptions.substring(0, mediaOptions.indexOf('|'));
                    } else {
                        messageHandler.sendMessage("Bitte Alias eingeben:");
                        alias = messageHandler.readMessage();
                    }
                    messageHandler.sendMessage("PT_TANMEDIA = " + alias);
                    retData.replace(0, retData.length(), alias);

                    break;

                // Bank-App / pushTAN: Freigabe in der App, kein TAN-Code.
                // hbci4j sendet NEED_PT_DECOUPLED und danach NEED_PT_DECOUPLED_RETRY
                // (Status 3956), solange die Freigabe noch nicht da ist.
                // RETRY soll nur warten und zurückkehren, damit die Bibliothek die Bank
                // erneut fragt. Ein zweiter Klick lässt den Ablauf stehen.
                case NEED_PT_DECOUPLED:
                case NEED_PT_DECOUPLED_RETRY: {
                    long now = System.currentTimeMillis();
                    if (reason == NEED_PT_DECOUPLED) {
                        decoupledSince = now;
                        decoupledLastNotice = now;
                        String hint = "Bitte jetzt in der Bank-App freigeben. Die App zeigt oft nur „Freigeben?“, ohne den Vorgang. Docman fragt die Bank danach selbst.";
                        String challenge = ChallengeMedia.buildChallengeXml(
                                "decoupled", hint, null, null, null, null);
                        messageHandler.sendChallenge(challenge);
                        if (isAutoMode()) {
                            throw new ScaRequiredException("decoupled", challenge);
                        }
                        break;
                    }
                    if (decoupledSince == 0L) {
                        decoupledSince = now;
                    }
                    if (now - decoupledSince > 150_000L) {
                        messageHandler.sendMessage("Die Freigabe in der Bank-App ist nicht rechtzeitig eingetroffen.");
                        throw new HBCI_Exception("Bank-App-Freigabe nicht bestätigt");
                    }
                    int pause = 3;
                    String rawPause = retData != null ? retData.toString().trim() : "";
                    if (rawPause.matches("\\d+")) {
                        try {
                            pause = Integer.parseInt(rawPause);
                        } catch (NumberFormatException ignored) {
                            pause = 3;
                        }
                    }
                    if (pause < 2) {
                        pause = 2;
                    }
                    if (pause > 10) {
                        pause = 10;
                    }
                    if (now - decoupledLastNotice > 12_000L) {
                        messageHandler.sendMessage("Warte auf die Freigabe in der Bank-App…");
                        decoupledLastNotice = now;
                    }
                    try {
                        Thread.sleep(pause * 1000L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                    break;
                }
                //
                ////////////////////////////////////////////////////////////////////////

                // Manche Fehlermeldungen werden hier ausgegeben
                case HAVE_ERROR:
                    messageHandler.sendMessage("Es ist ein Fehler aufgetreten: reason=" + reason + " msg=" + msg + " datatype="
                            + datatype + " ret=" + retData);
                    if (msg != null && msg.trim().length() > 0) {
                        messageHandler.sendMessage(msg);
                    }
                    break;

                case NEED_CONNECTION:
                    messageHandler.sendMessage("Verbindung zur Bank wird aufgebaut.");
                    break;
                case CLOSE_CONNECTION:
                    break;

                default:
                    if (msg != null && msg.trim().length() > 0) {
                        messageHandler.sendMessage("Default Callback: reason=" + reason + " msg=" + msg + " datatype="
                                + datatype + " ret=" + retData);
                    }
                    break;

            }
        }

        @Override
        public void status(HBCIPassport passport, int statusTag, Object[] o) {
            // status notifications from hbci4j
        }

    }

}
