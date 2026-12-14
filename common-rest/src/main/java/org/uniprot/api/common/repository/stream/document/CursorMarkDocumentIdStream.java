package org.uniprot.api.common.repository.stream.document;

import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.uniprot.api.common.repository.search.SolrRequest;
import org.uniprot.api.common.repository.stream.common.CursorMarkSolrStreamTemplate;

import lombok.Builder;

/**
 * @author sahmad
 * @created 26/01/2021
 */
@Builder
public class CursorMarkDocumentIdStream implements DocumentIdStream {
    private final CursorMarkSolrStreamTemplate cursorMarkSolrStreamTemplate;

    @Override
    public Stream<String> fetchIds(SolrRequest solrRequest) {
        return StreamSupport.stream(
                cursorMarkSolrStreamTemplate.create(solrRequest).spliterator(), false);
    }
}
