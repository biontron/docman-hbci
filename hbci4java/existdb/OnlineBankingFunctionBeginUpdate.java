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
 * Eine Signatur, damit function-lookup in eXist 5.2 die Funktion findet.
 */
public class OnlineBankingFunctionBeginUpdate extends BasicFunction {

	public final static FunctionSignature signature = new FunctionSignature(
			new QName("beginUpdate", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"Start HBCI/FinTS update on a background thread and return immediately",
			new SequenceType[] {
					new FunctionParameterSequenceType("AccountID", Type.STRING, Cardinality.EXACTLY_ONE, "AccountID"),
					new FunctionParameterSequenceType("Country", Type.STRING, Cardinality.EXACTLY_ONE, "Country DE"),
					new FunctionParameterSequenceType("Port", Type.INTEGER, Cardinality.ZERO_OR_ONE, "Port 443"),
					new FunctionParameterSequenceType("BLZ", Type.LONG, Cardinality.EXACTLY_ONE, "BLZ"),
					new FunctionParameterSequenceType("BIC", Type.STRING, Cardinality.EXACTLY_ONE, "BIC"),
					new FunctionParameterSequenceType("IBAN", Type.STRING, Cardinality.EXACTLY_ONE, "IBAN"),
					new FunctionParameterSequenceType("BankAccount", Type.STRING, Cardinality.EXACTLY_ONE, "Account number"),
					new FunctionParameterSequenceType("BankUserID", Type.STRING, Cardinality.EXACTLY_ONE, "User ID"),
					new FunctionParameterSequenceType("CustomerID", Type.STRING, Cardinality.EXACTLY_ONE, "Customer ID"),
					new FunctionParameterSequenceType("Secret", Type.STRING, Cardinality.EXACTLY_ONE, "Passport passphrase"),
					new FunctionParameterSequenceType("AuthType", Type.INTEGER, Cardinality.EXACTLY_ONE, "SecMech 9xx"),
					new FunctionParameterSequenceType("Pin", Type.STRING, Cardinality.EXACTLY_ONE, "Online PIN"),
					new FunctionParameterSequenceType("MessageURL", Type.STRING, Cardinality.ZERO_OR_ONE, "Message URL (PUT)"),
					new FunctionParameterSequenceType("ResponseURL", Type.STRING, Cardinality.ZERO_OR_ONE, "Response URL (GET)"),
					new FunctionParameterSequenceType("Authentication", Type.STRING, Cardinality.ZERO_OR_ONE, "Authentication Header"),
					new FunctionParameterSequenceType("PassportPath", Type.STRING, Cardinality.ZERO_OR_ONE, "Persistent passport file path"),
					new FunctionParameterSequenceType("Mode", Type.STRING, Cardinality.ZERO_OR_ONE, "interactive or auto"),
					new FunctionParameterSequenceType("StartDate", Type.DATE, Cardinality.EXACTLY_ONE, "Start-date YYYY-MM-DD"),
					new FunctionParameterSequenceType("EndDate", Type.DATE, Cardinality.EXACTLY_ONE, "End-date YYYY-MM-DD")
			},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.ZERO_OR_MORE, "started acknowledgement"));

	public OnlineBankingFunctionBeginUpdate(XQueryContext context) {
		super(context, signature);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		ValueSequence result = new ValueSequence();
		if (args == null) {
			return Sequence.EMPTY_SEQUENCE;
		}
		Date start;
		Date end;
		try {
			start = parseDay(args[17].getStringValue());
			end = parseDay(args[18].getStringValue());
		} catch (ParseException e) {
			result.add(new StringValue("Es ist ein unerwarteter Fehler beim Aufruf der Funktion aufgetreten: " + e));
			return result;
		}
		String started = OnlineBanking.beginUpdate(
				args[0].getStringValue(),
				args[1].getStringValue(),
				args[2].isEmpty() ? 443 : Integer.parseInt(args[2].getStringValue()),
				args[3].getStringValue(),
				args[4].getStringValue(),
				args[5].getStringValue(),
				args[6].getStringValue(),
				args[7].getStringValue(),
				args[8].getStringValue(),
				args[9].getStringValue(),
				Integer.parseInt(args[10].getStringValue()),
				args[11].getStringValue(),
				args[12].isEmpty() ? null : args[12].getStringValue(),
				args[13].isEmpty() ? null : args[13].getStringValue(),
				args[14].isEmpty() ? null : args[14].getStringValue(),
				args.length > 15 && !args[15].isEmpty() ? args[15].getStringValue() : null,
				args.length > 16 && !args[16].isEmpty() ? args[16].getStringValue() : "interactive",
				start,
				end);
		result.add(new StringValue(started));
		return result;
	}

	private static Date parseDay(String raw) throws ParseException {
		String day = raw == null ? "" : raw.trim();
		if (day.length() >= 10) {
			day = day.substring(0, 10);
		}
		return new SimpleDateFormat("yyyy-MM-dd").parse(day);
	}
}
