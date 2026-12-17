package org.uniprot.api.common.repository.stream.common;

import static org.apache.solr.client.solrj.SolrRequest.METHOD.POST;

import java.io.IOException;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrServerException;
import org.uniprot.api.common.exception.ForbiddenRequestException;
import org.uniprot.api.common.exception.ServiceException;
import org.uniprot.api.common.repository.search.SolrRequest;
import org.uniprot.api.common.repository.search.SolrRequestConverter;
import org.uniprot.api.common.repository.stream.store.StreamerConfigProperties;

import lombok.Builder;

@Builder
public class CursorMarkSolrStreamTemplate {
    private final SolrClient solrClient;
    private final SolrRequestConverter solrRequestConverter;
    private final StreamerConfigProperties streamConfig;

    public CursorMarkSolrIterable create(SolrRequest request) {
        SolrQuery query = solrRequestConverter.toCursorMarkSolrQuery(request);
        int maxResults = streamConfig.getStoreMaxCountToRetrieve();
        if (request.isLargeSolrStreamRestricted()
                && maxResults > 0
                && countResults(query) > maxResults) {
            throw new ForbiddenRequestException(
                    "Too many results to retrieve. Please refine your query or consider fetching batch by batch");
        }
        return new CursorMarkSolrIterable(
                solrClient, streamConfig.getCollection(), query, streamConfig.getIdFieldName());
    }

    private long countResults(SolrQuery query) {
        SolrQuery countQuery = query.getCopy();
        countQuery.setRows(0);
        countQuery.remove("sort");
        try {
            return solrClient
                    .query(streamConfig.getCollection(), countQuery, POST)
                    .getResults()
                    .getNumFound();
        } catch (SolrServerException | IOException e) {
            throw new ServiceException("Server error when querying Solr", e);
        }
    }
}
