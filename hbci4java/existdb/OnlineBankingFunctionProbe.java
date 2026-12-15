package hbci4java.existdb;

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
import org.exist.xquery.value.Type;
import org.exist.xquery.value.StringValue;

/**
 * Diagnose FinTS connection / login / accounts / GVs for the setup wizard.
 */
public class OnlineBankingFunctionProbe extends BasicFunction {

	private static SequenceType[] baseParams() {
		return new SequenceType[] {
				new FunctionParameterSequenceType("AccountID", Type.STRING, Cardinality.EXACTLY_ONE, "Session account id"),
				new FunctionParameterSequenceType("Country", Type.STRING, Cardinality.EXACTLY_ONE, "Country DE"),
				new FunctionParameterSequenceType("Port", Type.INTEGER, Cardinality.ZERO_OR_ONE, "Port 443"),
				new FunctionParameterSequenceType("BLZ", Type.STRING, Cardinality.EXACTLY_ONE, "BLZ"),
				new FunctionParameterSequenceType("BIC", Type.STRING, Cardinality.ZERO_OR_ONE, "BIC"),
				new FunctionParameterSequenceType("IBAN", Type.STRING, Cardinality.ZERO_OR_ONE, "IBAN"),
				new FunctionParameterSequenceType("BankAccount", Type.STRING, Cardinality.ZERO_OR_ONE, "Preferred account number"),
				new FunctionParameterSequenceType("BankUserID", Type.STRING, Cardinality.EXACTLY_ONE, "User ID"),
				new FunctionParameterSequenceType("CustomerID", Type.STRING, Cardinality.ZERO_OR_ONE, "Customer ID"),
				new FunctionParameterSequenceType("Secret", Type.STRING, Cardinality.EXACTLY_ONE, "Passport passphrase"),
				new FunctionParameterSequenceType("AuthType", Type.INTEGER, Cardinality.EXACTLY_ONE, "SecMech 9xx"),
				new FunctionParameterSequenceType("Pin", Type.STRING, Cardinality.EXACTLY_ONE, "Online PIN"),
				new FunctionParameterSequenceType("Hostname", Type.STRING, Cardinality.ZERO_OR_ONE, "Configured hostname"),
				new FunctionParameterSequenceType("PassportPath", Type.STRING, Cardinality.ZERO_OR_ONE, "Passport file path"),
				new FunctionParameterSequenceType("Mode", Type.STRING, Cardinality.ZERO_OR_ONE, "interactive or auto")
		};
	}

	/** 18-arg Probe inkl. MessageIn/Out (einzige registrierte Signatur ab 0.6.11). */
	public final static FunctionSignature signatureWithMessages = new FunctionSignature(
			new QName("probe", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"Probe FinTS with MessageIn/Out for interactive SCA/TAN; returns structured FinTSProbe XML (Proof Report)",
			new SequenceType[] {
					baseParams()[0], baseParams()[1], baseParams()[2], baseParams()[3], baseParams()[4],
					baseParams()[5], baseParams()[6], baseParams()[7], baseParams()[8], baseParams()[9],
					baseParams()[10], baseParams()[11], baseParams()[12], baseParams()[13], baseParams()[14],
					new FunctionParameterSequenceType("MessageUrl", Type.STRING, Cardinality.ZERO_OR_ONE, "MessageIn send URL"),
					new FunctionParameterSequenceType("ResponseUrl", Type.STRING, Cardinality.ZERO_OR_ONE, "MessageOut receive URL"),
					new FunctionParameterSequenceType("AuthHeader", Type.STRING, Cardinality.ZERO_OR_ONE, "HTTP Authorization header")
			},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.EXACTLY_ONE, "FinTSProbe XML"));

	/** @deprecated Alias — gleiche 18-arg Signatur; nicht parallel registrieren. */
	public final static FunctionSignature signature = signatureWithMessages;

	public OnlineBankingFunctionProbe(XQueryContext context, FunctionSignature signature) {
		super(context, signature);
	}

	public OnlineBankingFunctionProbe(XQueryContext context) {
		super(context, signatureWithMessages);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		if (args == null) {
			return Sequence.EMPTY_SEQUENCE;
		}
		try {
			String messageUrl = args.length > 15 && !args[15].isEmpty() ? args[15].getStringValue() : null;
			String responseUrl = args.length > 16 && !args[16].isEmpty() ? args[16].getStringValue() : null;
			String authHeader = args.length > 17 && !args[17].isEmpty() ? args[17].getStringValue() : null;
			String result = OnlineBanking.probe(
					args[0].getStringValue(),
					args[1].getStringValue(),
					args[2].isEmpty() ? 443 : Integer.parseInt(args[2].getStringValue()),
					args[3].getStringValue(),
					args[4].isEmpty() ? "" : args[4].getStringValue(),
					args[5].isEmpty() ? "" : args[5].getStringValue(),
					args[6].isEmpty() ? "" : args[6].getStringValue(),
					args[7].getStringValue(),
					args[8].isEmpty() ? "" : args[8].getStringValue(),
					args[9].getStringValue(),
					Integer.parseInt(args[10].getStringValue()),
					args[11].getStringValue(),
					args[12].isEmpty() ? null : args[12].getStringValue(),
					args.length > 13 && !args[13].isEmpty() ? args[13].getStringValue() : null,
					args.length > 14 && !args[14].isEmpty() ? args[14].getStringValue() : null,
					messageUrl,
					responseUrl,
					authHeader);
			return new StringValue(result);
		} catch (ScaRequiredException sca) {
			return new StringValue("<FinTSProbe hbci-module=\"" + OnlineBankingModule.VERSION
					+ "\" status=\"failed\" step=\"login\"><Error step=\"login\" code=\"SCA_REQUIRED\" type=\""
					+ ChallengeMedia.escapeXml(sca.getChallengeType()) + "\">" + sca.getChallengeXml()
					+ "</Error></FinTSProbe>");
		} catch (Exception e) {
			Throwable root = e;
			while (root.getCause() != null && root.getCause() != root) {
				root = root.getCause();
			}
			String detail = e.toString();
			if (root != e) {
				detail = detail + " | cause: " + root.toString();
			}
			return new StringValue("<FinTSProbe hbci-module=\"" + OnlineBankingModule.VERSION
					+ "\" status=\"failed\" step=\"error\"><Error step=\"error\">"
					+ ChallengeMedia.escapeXml(detail) + "</Error></FinTSProbe>");
		}
	}
}
