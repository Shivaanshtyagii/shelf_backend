package com.shelf.api.listings.integration;

import com.shelf.api.listings.repository.LocalCommunityStores;
import com.shelf.community.Messaging;
import com.shelf.community.Ratings;
import com.shelf.api.common.error.DomainException;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration(proxyBeanMethods=false)
class CommunityClients {
    @Bean
    Messaging messaging(Environment env, LocalCommunityStores local) {
        String url = env.getProperty("SHELF_MESSAGING_URL","");
        return url.isBlank() ? local.messaging() : remote(Messaging.class,url,env);
    }

    @Bean
    Ratings ratings(Environment env, LocalCommunityStores local) {
        String url = env.getProperty("SHELF_RATINGS_URL","");
        return url.isBlank() ? local.ratings() : remote(Ratings.class,url,env);
    }

    private <T> T remote(Class<T> type,String url,Environment env) {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(2000);
        transport.setReadTimeout(5000);
        var client = RestClient.builder().baseUrl(url).requestFactory(transport)
            .defaultHeaders(h -> h.setBasicAuth("shelf",env.getRequiredProperty("SHELF_COMMUNITY_SECRET")))
            .defaultStatusHandler(s -> s.isError(), (req,res) -> {
                if(res.getStatusCode()==HttpStatus.NOT_FOUND) throw DomainException.missing("Resource unavailable.");
                if(res.getStatusCode()==HttpStatus.BAD_REQUEST) throw DomainException.badRequest("Invalid request.");
                throw DomainException.unavailable("Community service temporarily unavailable.");
            }).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build().createClient(type);
    }
}
