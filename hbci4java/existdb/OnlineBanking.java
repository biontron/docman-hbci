package hbci4java.existdb;

import java.io.File;
import java.io.Console;
import java.util.Date;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Base64;
import java.nio.charset.StandardCharsets;

/**
 * Container for managing online banking accounts.
 */
public class OnlineBanking {

    private static Map<String, Object> accountMap = new LinkedHashMap<>();

    /** Ein FinTS-Dialog pro Kontoschlüssel, immer auf dem Thread, der initialize aufgerufen hat. */
    private static final ConcurrentHashMap<String, UpdateJob> updateJobs = new ConcurrentHashMap<>();

    private static final class UpdateJob {
        volatile String state = "running";
        volatile String result = "";
        volatile boolean importClaimed = false;
        volatile Thread thread;
    }

    private static final java.text.SimpleDateFormat isoDateFormat = new java.text.SimpleDateFormat("yyyy-MM-dd");

    public OnlineBanking() {
    }

    public static String defaultPassportPath(String accountId) {
        String base = System.getProperty("exist.home");
        if (base == null || base.length() == 0) {
            base = System.getProperty("user.home");
        }
        File dir = new File(base, "docman-passports");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, "passport_" + accountId + ".dat").getAbsolutePath();
    }

    public static void main(String[] args) throws Exception {
        Calendar cal = Calendar.getInstance();

        Integer pPort = 443;
        String pBlz = args[1];
        String pBic = args[2];
        String pIban = args[3];
        String pBankAccount = args[4];
        String pBankUserID = args[5];
        String pCustomerID = args[6];

        Integer pAuthType = 901;
        String pPin = null;

        String pMessageUrl = null;
        String pResponseUrl = null;
        String pUsername = null;
        String pPassword = null;

        String pAuthHeaderValue = "";
        if (args.length >= 11) {
            pMessageUrl = args[7];
            pResponseUrl = args[8];
            pUsername = args[9];
            pPassword = args[10];
            String auth = pUsername + ":" + pPassword;
            byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
            pAuthHeaderValue = "Basic " + new String(encodedAuth);
        }

        cal.setTime(new Date());
        cal.add(Calendar.DAY_OF_MONTH, -15);
        Date pStartDate = cal.getTime();
        cal.add(Calendar.DAY_OF_MONTH, +14);
        Date pEndDate = cal.getTime();

        Console console = System.console();
        pPin = console.readLine("Bitte PIN eingeben:");

        System.out.println(initialize("Account1", "DE", pPort, pBlz, pBic, pIban, pBankAccount, pBankUserID,
                pCustomerID, "Geheim", pAuthType, pPin, pMessageUrl, pResponseUrl, pAuthHeaderValue,
                defaultPassportPath("Account1"), "interactive", true));
        System.out.println(getTransactions("Account1", pStartDate, pEndDate));
    }

    public static String initialize(String AccountID, String Country, Integer Port, String Blz,
            String Bic, String Iban, String BankAccount, String BankUserID, String CustomerID, String Secret,
            Integer AuthType, String Pin, String MessageUrl, String ResponseUrl, String AuthHeaderValue,
            String PassportPath, String Mode, Boolean Debug) throws Exception {

        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            // Re-init must be idempotent: a previous QR/TAN wait that timed out leaves
            // the AccountID in the map and otherwise blocks every retry with "already exist".
            if (accountMap.get(AccountID) != null) {
                System.out.println("### re-initialize: closing stale AccountID '" + AccountID + "'");
                closeQuiet(AccountID);
            }

            String passport = PassportPath;
            if (passport == null || passport.trim().length() == 0) {
                passport = defaultPassportPath(AccountID);
            }
            String mode = Mode;
            if (mode == null || mode.trim().length() == 0) {
                mode = "interactive";
            }

            OnlineBankingAccount myAccount = new OnlineBankingAccount(Country, Port, Blz, Bic, Iban, BankAccount,
                    BankUserID, CustomerID, Secret, AuthType, Pin, passport, MessageUrl, ResponseUrl, AuthHeaderValue,
                    mode, Debug);
            accountMap.put(AccountID, myAccount);
            try {
                // Sperre bleibt bis close(), damit ein zweites Konto denselben Keystore nicht parallel öffnet.
                return myAccount.initialize();
            } catch (ScaRequiredException sca) {
                accountMap.remove(AccountID);
                try {
                    myAccount.close();
                } catch (Exception ignored) {
                }
                OnlineBankingAccount.releaseDialog();
                return "<Error code=\"SCA_REQUIRED\" type=\"" + ChallengeMedia.escapeXml(sca.getChallengeType())
                        + "\">" + sca.getChallengeXml() + "</Error>";
            } catch (Exception e) {
                accountMap.remove(AccountID);
                try {
                    myAccount.close();
                } catch (Exception ignored) {
                }
                OnlineBankingAccount.releaseDialog();
                throw e;
            }
        } catch (RuntimeException e) {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
            throw e;
        }
    }

    public static String probe(String AccountID, String Country, Integer Port, String Blz, String Bic, String Iban,
            String BankAccount, String BankUserID, String CustomerID, String Secret, Integer AuthType, String Pin,
            String Hostname, String PassportPath, String Mode) throws Exception {
        return probe(AccountID, Country, Port, Blz, Bic, Iban, BankAccount, BankUserID, CustomerID, Secret, AuthType,
                Pin, Hostname, PassportPath, Mode, null, null, null);
    }

    public static String probe(String AccountID, String Country, Integer Port, String Blz, String Bic, String Iban,
            String BankAccount, String BankUserID, String CustomerID, String Secret, Integer AuthType, String Pin,
            String Hostname, String PassportPath, String Mode, String MessageUrl, String ResponseUrl,
            String AuthHeaderValue) throws Exception {

        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            if (accountMap.get(AccountID) != null) {
                closeQuiet(AccountID);
            }
            String passport = PassportPath;
            if (passport == null || passport.trim().length() == 0) {
                passport = defaultPassportPath(AccountID);
            }
            String mode = Mode;
            if (mode == null || mode.trim().length() == 0) {
                // Ohne Message-URLs kein interaktives TAN-Warten (wuerde haengen).
                boolean hasMsg = MessageUrl != null && MessageUrl.trim().length() > 0
                        && ResponseUrl != null && ResponseUrl.trim().length() > 0;
                mode = hasMsg ? "interactive" : "auto";
            }
            OnlineBankingAccount myAccount = new OnlineBankingAccount(Country, Port, Blz, Bic, Iban, BankAccount,
                    BankUserID, CustomerID, Secret, AuthType, Pin, passport, MessageUrl, ResponseUrl, AuthHeaderValue,
                    mode, false);
            accountMap.put(AccountID, myAccount);
            try {
                String xml = myAccount.probe(Hostname);
                closeQuiet(AccountID);
                return xml;
            } catch (ScaRequiredException sca) {
                closeQuiet(AccountID);
                throw sca;
            } catch (Exception e) {
                closeQuiet(AccountID);
                throw e;
            }
        } finally {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
        }
    }

    public static String getTransactions(String AccountID, Date StartDate, Date EndDate) throws Exception {
        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            OnlineBankingAccount myAccount = (OnlineBankingAccount) accountMap.get(AccountID);
            if (myAccount == null) {
                return "Account ID '" + AccountID + "' does not exist.";
            }
            try {
                return myAccount.getTransactions(StartDate, EndDate);
            } catch (ScaRequiredException sca) {
                closeQuiet(AccountID);
                return "<Error code=\"SCA_REQUIRED\" type=\"" + ChallengeMedia.escapeXml(sca.getChallengeType())
                        + "\">" + sca.getChallengeXml() + "</Error>";
            }
        } finally {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
        }
    }

    public static String arangeBankTransfer(String AccountID, String RecipientCountry, String RecipientBic,
            String RecipientIban, String RecipientName, Date Date, double CurrencyAmount, String CurrencyUnit,
            String UsageText) throws Exception {
        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            OnlineBankingAccount myAccount = (OnlineBankingAccount) accountMap.get(AccountID);
            if (myAccount == null) {
                return "Account ID '" + AccountID + "' does not exist.";
            }
            try {
                return myAccount.arangeBankTransfer(RecipientCountry, RecipientBic, RecipientIban, RecipientName, Date,
                        CurrencyAmount, CurrencyUnit, UsageText);
            } catch (ScaRequiredException sca) {
                closeQuiet(AccountID);
                return "<Error code=\"SCA_REQUIRED\" type=\"" + ChallengeMedia.escapeXml(sca.getChallengeType())
                        + "\">" + sca.getChallengeXml() + "</Error>";
            }
        } finally {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
        }
    }

    public static String arangeDirectDebit(String AccountID, String DebtorCountry, String DebtorBic, String DebtorIban,
            String DebtorName, Date Date, double CurrencyAmount, String CurrencyUnit, String UsageText,
            String MandateId, Date MandateDate, String CreditorId) throws Exception {
        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            OnlineBankingAccount myAccount = (OnlineBankingAccount) accountMap.get(AccountID);
            if (myAccount == null) {
                return "Account ID '" + AccountID + "' does not exist.";
            }
            try {
                return myAccount.arangeDirectDebit(DebtorCountry, DebtorBic, DebtorIban, DebtorName, Date,
                        CurrencyAmount, CurrencyUnit, UsageText, MandateId, MandateDate, CreditorId);
            } catch (ScaRequiredException sca) {
                closeQuiet(AccountID);
                return "<Error code=\"SCA_REQUIRED\" type=\"" + ChallengeMedia.escapeXml(sca.getChallengeType())
                        + "\">" + sca.getChallengeXml() + "</Error>";
            }
        } finally {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
        }
    }

    public static String arangeInternalTransfer(String AccountID, String DestCountry, String DestBic, String DestIban,
            String DestName, Date Date, double CurrencyAmount, String CurrencyUnit, String UsageText) throws Exception {
        boolean acquired = OnlineBankingAccount.acquireDialog();
        try {
            OnlineBankingAccount myAccount = (OnlineBankingAccount) accountMap.get(AccountID);
            if (myAccount == null) {
                return "Account ID '" + AccountID + "' does not exist.";
            }
            try {
                return myAccount.arangeInternalTransfer(DestCountry, DestBic, DestIban, DestName, Date, CurrencyAmount,
                        CurrencyUnit, UsageText);
            } catch (ScaRequiredException sca) {
                closeQuiet(AccountID);
                return "<Error code=\"SCA_REQUIRED\" type=\"" + ChallengeMedia.escapeXml(sca.getChallengeType())
                        + "\">" + sca.getChallengeXml() + "</Error>";
            }
        } finally {
            if (acquired) {
                OnlineBankingAccount.releaseDialog();
            }
        }
    }

    /**
     * Startet Anmeldung, Umsatzabruf und close auf einem Daemon-Thread.
     * Der HTTP-Aufruf kehrt sofort zurück. Status über {@link #updateJob(String, String)}.
     */
    public static String beginUpdate(String AccountID, String Country, Integer Port, String Blz,
            String Bic, String Iban, String BankAccount, String BankUserID, String CustomerID, String Secret,
            Integer AuthType, String Pin, String MessageUrl, String ResponseUrl, String AuthHeaderValue,
            String PassportPath, String Mode, Date StartDate, Date EndDate) {
        synchronized (updateJobs) {
            UpdateJob existing = updateJobs.get(AccountID);
            if (existing != null && "running".equals(existing.state)
                    && existing.thread != null && existing.thread.isAlive()) {
                return "<started account-key=\"" + ChallengeMedia.escapeXml(AccountID) + "\" already=\"true\"/>";
            }
            UpdateJob job = new UpdateJob();
            Thread worker = new Thread(() -> runUpdateJob(job, AccountID, Country, Port, Blz, Bic, Iban, BankAccount,
                    BankUserID, CustomerID, Secret, AuthType, Pin, MessageUrl, ResponseUrl, AuthHeaderValue,
                    PassportPath, Mode, StartDate, EndDate), "fints-" + AccountID);
            worker.setDaemon(true);
            job.thread = worker;
            updateJobs.put(AccountID, job);
            worker.start();
            return "<started account-key=\"" + ChallengeMedia.escapeXml(AccountID) + "\"/>";
        }
    }

    /**
     * @param action state, result oder claim
     */
    public static String updateJob(String AccountID, String action) {
        UpdateJob job = updateJobs.get(AccountID);
        if ("state".equals(action)) {
            if (job == null) {
                return "absent";
            }
            if (!"done".equals(job.state)) {
                return "running";
            }
            return job.importClaimed ? "imported" : "done";
        }
        if ("result".equals(action)) {
            return job == null || job.result == null ? "" : job.result;
        }
        if ("claim".equals(action)) {
            if (job == null || !"done".equals(job.state)) {
                return "false";
            }
            synchronized (job) {
                if (job.importClaimed) {
                    return "false";
                }
                job.importClaimed = true;
                return "true";
            }
        }
        return "";
    }

    private static void runUpdateJob(UpdateJob job, String AccountID, String Country, Integer Port, String Blz,
            String Bic, String Iban, String BankAccount, String BankUserID, String CustomerID, String Secret,
            Integer AuthType, String Pin, String MessageUrl, String ResponseUrl, String AuthHeaderValue,
            String PassportPath, String Mode, Date StartDate, Date EndDate) {
        Thread.currentThread().setContextClassLoader(OnlineBanking.class.getClassLoader());
        if (OnlineBankingAccount.dialogHeldByOther() && MessageUrl != null && MessageUrl.trim().length() > 0) {
            try {
                new HttpMessageHandler(MessageUrl, ResponseUrl, AuthHeaderValue).sendMessage(
                        "Ein anderes Konto wird noch per FinTS abgerufen. Dieses Konto wartet, bis die Verbindung frei ist.");
            } catch (Exception ignored) {
            }
        }
        try {
            String init = initialize(AccountID, Country, Port, Blz, Bic, Iban, BankAccount, BankUserID, CustomerID,
                    Secret, AuthType, Pin, MessageUrl, ResponseUrl, AuthHeaderValue, PassportPath, Mode, Boolean.FALSE);
            if (initFailed(init)) {
                job.result = init == null ? "" : init;
                return;
            }
            String transactions = getTransactions(AccountID, StartDate, EndDate);
            job.result = transactions == null ? "" : transactions;
        } catch (Exception e) {
            job.result = "Es ist ein unerwarteter Fehler beim Aufruf der Funktion aufgetreten: " + e;
        } finally {
            closeQuiet(AccountID);
            OnlineBankingAccount.releaseDialog();
            job.state = "done";
        }
    }

    private static boolean initFailed(String init) {
        if (init == null || init.trim().length() == 0) {
            return true;
        }
        return init.contains("SCA_REQUIRED")
                || init.contains("unerwarteter Fehler")
                || init.contains("initialize failed")
                || init.contains("kann kein Passport")
                || init.contains("already exist")
                || init.contains("<Error");
    }

    public static String close(String AccountID) throws Exception {
        try {
            return closeAccount(AccountID);
        } finally {
            OnlineBankingAccount.releaseDialog();
        }
    }

    private static String closeAccount(String AccountID) throws Exception {
        OnlineBankingAccount myAccount = (OnlineBankingAccount) accountMap.get(AccountID);
        if (myAccount == null) {
            return "Account ID '" + AccountID + "' does not exist.";
        }
        accountMap.remove(AccountID);
        myAccount.close();
        return "Account ID '" + AccountID + "' has been closed.";
    }

    public static String resetPassport(String AccountID, String PassportPath) throws Exception {
        closeQuiet(AccountID);
        String path = PassportPath;
        if (path == null || path.trim().length() == 0) {
            path = defaultPassportPath(AccountID);
        }
        File f = new File(path);
        boolean deleted = false;
        if (f.exists()) {
            deleted = f.delete();
        }
        File bak = new File(path + ".bak");
        if (bak.exists()) {
            bak.delete();
        }
        return "<ResetPassport account=\"" + ChallengeMedia.escapeXml(AccountID) + "\" path=\""
                + ChallengeMedia.escapeXml(path) + "\" deleted=\"" + deleted + "\"/>";
    }

    private static void closeQuiet(String AccountID) {
        try {
            if (accountMap.get(AccountID) != null) {
                closeAccount(AccountID);
            }
        } catch (Exception ignored) {
        }
    }
}
