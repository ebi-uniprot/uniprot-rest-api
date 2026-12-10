package org.uniprot.api.rest.service.query.processor;

import java.util.List;

import org.apache.lucene.queryparser.flexible.core.nodes.FieldQueryNode;
import org.apache.lucene.queryparser.flexible.core.nodes.QueryNode;
import org.apache.lucene.queryparser.flexible.core.nodes.QuotedFieldQueryNode;
import org.apache.lucene.queryparser.flexible.core.parser.EscapeQuerySyntax;
import org.apache.lucene.queryparser.flexible.core.processors.QueryNodeProcessorImpl;

/** Expands individual spelling variants into an OR at the term's query position. */
class SpellingSynonymQueryNodeProcessor extends QueryNodeProcessorImpl {
    @Override
    protected QueryNode preProcessNode(QueryNode node) {
        return node;
    }

    @Override
    protected QueryNode postProcessNode(QueryNode node) {
        if (isUnquotedTermNode(node)) {
            FieldQueryNode term = (FieldQueryNode) node;
            String synonym = SpellingSynonyms.synonymFor(term.getTextAsString());
            if (synonym != null) {
                return new SpellingSynonymFieldQueryNode(term, synonym);
            }
        }
        return node;
    }

    private static boolean isUnquotedTermNode(QueryNode node) {
        return node instanceof FieldQueryNode && !(node instanceof QuotedFieldQueryNode);
    }

    @Override
    protected List<QueryNode> setChildrenOrder(List<QueryNode> children) {
        return children;
    }

    private static class SpellingSynonymFieldQueryNode extends FieldQueryNode {
        private final FieldQueryNode source;
        private final String synonym;

        SpellingSynonymFieldQueryNode(FieldQueryNode source, String synonym) {
            super(source.getField(), source.getText(), source.getBegin(), source.getEnd());
            this.source = source;
            this.synonym = synonym;
        }

        @Override
        public CharSequence toQueryString(EscapeQuerySyntax escaper) {
            String original = source.toQueryString(escaper).toString();
            int separator = original.indexOf(':');
            if (separator < 0) {
                return "(" + original + " OR " + synonym + ")";
            }
            String field = original.substring(0, separator + 1);
            return "(" + original + " OR " + field + synonym + ")";
        }
    }
}
