package hbci4java.existdb;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;

import org.exist.dom.QName;
import org.exist.xquery.BasicFunction;
import org.exist.xquery.Cardinality;
import org.exist.xquery.FunctionSignature;
import org.exist.xquery.XPathException;
import org.exist.xquery.XQueryContext;
import org.exist.xquery.value.FunctionParameterSequenceType;
import org.exist.xquery.value.FunctionReturnSequenceType;
import org.exist.xquery.value.Sequence;
import org.exist.xquery.value.SequenceType;
import org.exist.xquery.value.StringValue;
import org.exist.xquery.value.Type;
import org.exist.xquery.value.ValueSequence;

/**
 * Startet den FinTS-Dialog auf einem eigenen Thread und kehrt sofort zurück.
 * Genau ein String-Argument: ein statischer 19-Argument-Aufruf lädt module_banking
 * in eXist nicht (HTTP 405), und function-lookup auf Arity 19 bleibt leer.
 */
public class OnlineBankingFunctionBeginUpdate extends BasicFunction {

	public final static FunctionSignature signature = new FunctionSignature(
			new QName("beginUpdate", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"Start HBCI/FinTS update on a background thread. Argument is an XML specification.",
			new SequenceType[] {
					new FunctionParameterSequenceType("Spec", Type.STRING, Cardinality.EXACTLY_ONE,
							"XML with account-key, country, port, blz, bic, iban, account, user, customer, secret, auth-type, pin, message-in, message-out, auth-header, passport, mode, start, end")
			},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.ZERO_OR_MORE, "started acknowledgement"));

	public OnlineBankingFunctionBeginUpdate(XQueryContext context) {
		super(context, signature);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		ValueSequence result = new ValueSequence();
		if (args == null || args.length == 0 || args[0].isEmpty()) {
			result.add(new StringValue("beginUpdate: Spezifikation fehlt"));
			return result;
		}
		String xml = args[0].getStringValue();
		Date start;
		Date end;
		int port;
		int authType;
		try {
			start = parseDay(tag(xml, "start"));
			end = parseDay(tag(xml, "end"));
			String portText = tag(xml, "port");
			port = portText.length() == 0 ? 443 : Integer.parseInt(portText);
			authType = Integer.parseInt(tag(xml, "auth-type"));
		} catch (ParseException e) {
			result.add(new StringValue("Es ist ein unerwarteter Fehler beim Aufruf der Funktion aufgetreten: " + e));
			return result;
		} catch (NumberFormatException e) {
			result.add(new StringValue("Es ist ein unerwarteter Fehler beim Aufruf der Funktion aufgetreten: " + e));
			return result;
		}
		String started = OnlineBanking.beginUpdate(
				tag(xml, "account-key"),
				emptyAs(tag(xml, "country"), "DE"),
				Integer.valueOf(port),
				tag(xml, "blz"),
				tag(xml, "bic"),
				tag(xml, "iban"),
				tag(xml, "account"),
				tag(xml, "user"),
				tag(xml, "customer"),
				tag(xml, "secret"),
				Integer.valueOf(authType),
				tag(xml, "pin"),
				emptyToNull(tag(xml, "message-in")),
				emptyToNull(tag(xml, "message-out")),
				emptyToNull(tag(xml, "auth-header")),
				emptyToNull(tag(xml, "passport")),
				emptyAs(tag(xml, "mode"), "interactive"),
				start,
				end);
		result.add(new StringValue(started));
		return result;
	}

	private static String emptyAs(String value, String fallback) {
		return value == null || value.length() == 0 ? fallback : value;
	}

	private static String emptyToNull(String value) {
		return value == null || value.length() == 0 ? null : value;
	}

	private static String tag(String xml, String name) {
		String open = "<" + name + ">";
		String close = "</" + name + ">";
		int start = xml.indexOf(open);
		if (start < 0) {
			return "";
		}
		int end = xml.indexOf(close, start + open.length());
		if (end < 0) {
			return "";
		}
		return unescape(xml.substring(start + open.length(), end).trim());
	}

	private static String unescape(String value) {
		return value
				.replace("&lt;", "<")
				.replace("&gt;", ">")
				.replace("&quot;", "\"")
				.replace("&apos;", "'")
				.replace("&amp;", "&");
	}

	private static Date parseDay(String raw) throws ParseException {
		String day = raw == null ? "" : raw.trim();
		if (day.length() >= 10) {
			day = day.substring(0, 10);
		}
		return new SimpleDateFormat("yyyy-MM-dd").parse(day);
	}
}
