package hbci4java.existdb;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class HttpMessageHandler extends MessageHandler {

    private static final String USER_AGENT = "HBCI/1.0";
    /** Gesamtes Warten auf App-Freigabe / TAN (Receive-Endpoint blockiert max. ~60s pro GET). */
    private static final long READ_TIMEOUT_MS = 180_000L;

    private String SendUrl = null;
    private String ReceiveUrl = null;
    private String AuthHeaderValue = null;

    public HttpMessageHandler(String sendURL, String receiveURL, String authHeaderValue) {
        this.SendUrl = sendURL;
        this.ReceiveUrl = receiveURL;
        this.AuthHeaderValue = authHeaderValue;
    }

    public static void main(String[] args) {
        String messageUrl = args[0];
        String responseUrl = args[1];
        String httpUser = args[2];
        String httpPass = args[3];

        String auth = httpUser + ":" + httpPass;
        byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
        String authHeaderValue = "Basic " + new String(encodedAuth);

        HttpMessageHandler handler = new HttpMessageHandler(messageUrl, responseUrl, authHeaderValue);
        handler.sendMessage("<Test/>");
        System.out.println("Message: " + handler.readMessage());
    }

    public String readMessage() {
        long deadline = System.currentTimeMillis() + READ_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            String body = getOnce();
            if (body != null && body.trim().length() > 0) {
                return body.trim();
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        System.err.println("readMessage timeout after " + (READ_TIMEOUT_MS / 1000) + "s from '" + this.ReceiveUrl + "'");
        return "";
    }

    private String getOnce() {
        HttpURLConnection urlConnection = null;
        try {
            URL obj = new URL(this.ReceiveUrl);
            urlConnection = (HttpURLConnection) obj.openConnection();
            urlConnection.setRequestMethod("GET");
            urlConnection.setConnectTimeout(15_000);
            // Receive-Endpoint wartet bis 60s — Client etwas laenger.
            urlConnection.setReadTimeout(70_000);
            urlConnection.setRequestProperty("User-Agent", USER_AGENT);
            if (AuthHeaderValue != null && AuthHeaderValue.trim().length() > 0) {
                urlConnection.setRequestProperty("Authorization", AuthHeaderValue);
            }
            urlConnection.setRequestProperty("Accept", "application/xml, text/plain, */*");

            int responseCode = urlConnection.getResponseCode();
            Reader streamReader = responseCode >= 400
                    ? new InputStreamReader(urlConnection.getErrorStream() != null
                            ? urlConnection.getErrorStream()
                            : urlConnection.getInputStream(), StandardCharsets.UTF_8)
                    : new InputStreamReader(urlConnection.getInputStream(), StandardCharsets.UTF_8);
            BufferedReader in = new BufferedReader(streamReader);
            StringBuilder response = new StringBuilder();
            String inputLine;
            while ((inputLine = in.readLine()) != null) {
                response.append(inputLine);
            }
            in.close();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                System.err.println("GET " + this.ReceiveUrl + " -> " + responseCode);
            }
            return response.toString();
        } catch (Exception e) {
            System.err.println("ERROR: GET " + this.ReceiveUrl + ": " + e);
            return "";
        } finally {
            if (urlConnection != null) {
                urlConnection.disconnect();
            }
        }
    }

    public void sendMessage(String message) {
        if (message == null || message.trim().length() == 0) {
            return;
        }
        HttpURLConnection urlConnection = null;
        try {
            URL obj = new URL(this.SendUrl);
            urlConnection = (HttpURLConnection) obj.openConnection();
            urlConnection.setRequestMethod("PUT");
            urlConnection.setConnectTimeout(15_000);
            urlConnection.setReadTimeout(30_000);
            urlConnection.setRequestProperty("User-Agent", USER_AGENT);
            if (AuthHeaderValue != null && AuthHeaderValue.trim().length() > 0) {
                urlConnection.setRequestProperty("Authorization", AuthHeaderValue);
            }
            urlConnection.setRequestProperty("Accept", "application/xml, text/plain, */*");
            // text/plain: Challenge-XML und Klartext sicher als Body, ohne XML-Parse-Fallen.
            urlConnection.setRequestProperty("Content-Type", "text/plain; charset=UTF-8");
            urlConnection.setDoOutput(true);

            OutputStreamWriter out = new OutputStreamWriter(urlConnection.getOutputStream(), StandardCharsets.UTF_8);
            out.write(message);
            out.close();

            int responseCode = urlConnection.getResponseCode();
            System.out.println("PUT " + this.SendUrl + " -> " + responseCode + " (" + message.length() + " chars)");
            if (responseCode < 200 || responseCode >= 300) {
                System.err.println("PUT failed for '" + this.SendUrl + "' code=" + responseCode);
            }
        } catch (Exception e) {
            System.err.println("ERROR: PUT " + this.SendUrl + ": " + e);
        } finally {
            if (urlConnection != null) {
                urlConnection.disconnect();
            }
        }
    }
}
