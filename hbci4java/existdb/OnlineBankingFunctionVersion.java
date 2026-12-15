package hbci4java.existdb;

import org.exist.dom.QName;
import org.exist.xquery.BasicFunction;
import org.exist.xquery.Cardinality;
import org.exist.xquery.FunctionSignature;
import org.exist.xquery.XPathException;
import org.exist.xquery.XQueryContext;

import org.exist.xquery.value.FunctionReturnSequenceType;
import org.exist.xquery.value.Sequence;
import org.exist.xquery.value.SequenceType;
import org.exist.xquery.value.Type;
import org.exist.xquery.value.StringValue;

/**
 * Returns the loaded hbci4java module version (proof that the expected XAR is active).
 */
public class OnlineBankingFunctionVersion extends BasicFunction {

	public final static FunctionSignature signature = new FunctionSignature(
			new QName("version", OnlineBankingModule.NAMESPACE_URI, OnlineBankingModule.PREFIX),
			"Return the loaded hbci4java module version string",
			new SequenceType[] {},
			new FunctionReturnSequenceType(Type.STRING, Cardinality.EXACTLY_ONE, "module version"));

	public OnlineBankingFunctionVersion(XQueryContext context) {
		super(context, signature);
	}

	public Sequence eval(Sequence[] args, Sequence contextSequence) throws XPathException {
		return new StringValue(OnlineBankingModule.VERSION);
	}
}
