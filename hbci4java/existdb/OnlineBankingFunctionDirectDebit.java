package hbci4java.existdb;

import java.util.Date;
import java.text.ParseException;
import java.text.SimpleDateFormat;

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
import org.exist.xquery.value.ValueSequence;
import org.exist.xquery.value.StringValue;

public class OnlineBankingFunctionDirectDebit extends BasicFunction {

	public final static FunctionSignature signature = new FunctionSignature(
			new QName("arangeDirectDebit", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"SEPA direct debit (LastSEPA)",
			new SequenceType[] {
					new FunctionParameterSequenceType("AccountID", Type.STRING, Cardinality.EXACTLY_ONE, "Session id"),
					new FunctionParameterSequenceType("DebtorCountry", Type.STRING, Cardinality.EXACTLY_ONE, "DE"),
					new FunctionParameterSequenceType("DebtorBic", Type.STRING, Cardinality.ZERO_OR_ONE, "BIC"),
					new FunctionParameterSequenceType("DebtorIban", Type.STRING, Cardinality.EXACTLY_ONE, "IBAN"),
					new FunctionParameterSequenceType("DebtorName", Type.STRING, Cardinality.EXACTLY_ONE, "Name"),
					new FunctionParameterSequenceType("Date", Type.DATE, Cardinality.EXACTLY_ONE, "Execution date"),
					new FunctionParameterSequenceType("CurrencyAmount", Type.DOUBLE, Cardinality.EXACTLY_ONE, "Amount"),
					new FunctionParameterSequenceType("CurrencyUnit", Type.STRING, Cardinality.EXACTLY_ONE, "EUR"),
					new FunctionParameterSequenceType("UsageText", Type.STRING, Cardinality.ZERO_OR_ONE, "Usage"),
					new FunctionParameterSequenceType("MandateId", Type.STRING, Cardinality.EXACTLY_ONE, "Mandate id"),
					new FunctionParameterSequenceType("MandateDate", Type.DATE, Cardinality.EXACTLY_ONE, "Mandate date"),
					new FunctionParameterSequenceType("CreditorId", Type.STRING, Cardinality.EXACTLY_ONE, "Creditor id")
			},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.EXACTLY_ONE, "TransferResult XML"));

	public OnlineBankingFunctionDirectDebit(XQueryContext context) {
		super(context, signature);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		ValueSequence result = new ValueSequence();
		if (args == null) {
			return Sequence.EMPTY_SEQUENCE;
		}
		SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd");
		try {
			Date date = iso.parse(args[5].getStringValue());
			Date mandateDate = iso.parse(args[10].getStringValue());
			String xml = OnlineBanking.arangeDirectDebit(
					args[0].getStringValue(),
					args[1].getStringValue(),
					args[2].isEmpty() ? "" : args[2].getStringValue(),
					args[3].getStringValue(),
					args[4].getStringValue(),
					date,
					Double.parseDouble(args[6].getStringValue()),
					args[7].getStringValue(),
					args[8].isEmpty() ? "" : args[8].getStringValue(),
					args[9].getStringValue(),
					mandateDate,
					args[11].getStringValue());
			result.add(new StringValue(xml));
		} catch (ParseException e) {
			result.add(new StringValue("<TransferResult ok=\"false\"><Error>ParseException: " + e + "</Error></TransferResult>"));
		} catch (Exception e) {
			result.add(new StringValue("<TransferResult ok=\"false\"><Error>" + ChallengeMedia.escapeXml(e.toString())
					+ "</Error></TransferResult>"));
		}
		return result;
	}
}
