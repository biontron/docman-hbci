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
import org.exist.xquery.value.StringValue;
import org.exist.xquery.value.Type;
import org.exist.xquery.value.ValueSequence;

/** state, result oder claim für einen laufenden FinTS-Hintergrundabruf. */
public class OnlineBankingFunctionUpdateJob extends BasicFunction {

	public final static FunctionSignature signature = new FunctionSignature(
			new QName("updateJob", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"Read or claim a background HBCI/FinTS update. Action is state, result or claim.",
			new SequenceType[] {
					new FunctionParameterSequenceType("AccountID", Type.STRING, Cardinality.EXACTLY_ONE, "AccountID"),
					new FunctionParameterSequenceType("Action", Type.STRING, Cardinality.EXACTLY_ONE, "state, result or claim")
			},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.ZERO_OR_MORE, "job state, payload or claim flag"));

	public OnlineBankingFunctionUpdateJob(XQueryContext context) {
		super(context, signature);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		ValueSequence result = new ValueSequence();
		if (args == null) {
			return Sequence.EMPTY_SEQUENCE;
		}
		result.add(new StringValue(OnlineBanking.updateJob(args[0].getStringValue(), args[1].getStringValue())));
		return result;
	}
}
