package dev.lavalink.youtube.http

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterfaceManager
import dev.lavalink.youtube.clients.skeleton.Client
import dev.lavalink.youtube.oauth.OauthClient
import dev.lavalink.youtube.oauth.OauthConstants
import dev.lavalink.youtube.oauth.OauthToken
import dev.lavalink.youtube.oauth.YoutubeOauth2Handler
import org.apache.hc.client5.http.classic.methods.HttpGet
import org.apache.hc.client5.http.classic.methods.HttpPost
import org.apache.hc.client5.http.protocol.HttpClientContext
import spock.lang.Specification

class YoutubeHttpContextFilterSpec extends Specification {

    def "onRequest preserves CONSENT cookie from BaseYoutubeHttpContextFilter without duplicating on retry"() {
        given:
        def oauthHandler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def tokenTracker = new YoutubeAccessTokenTracker(Mock(HttpInterfaceManager))
        def filter = new YoutubeHttpContextFilter(tokenTracker, oauthHandler)
        def context = HttpClientContext.create()
        def request = new HttpGet("https://www.youtube.com/embed/dQw4w9WgXcQ")

        when:
        filter.onRequest(context, request, false)
        filter.onRequest(context, request, true)

        then:
        def cookies = request.getHeaders("Cookie")
        cookies.length == 1
        cookies[0].value.contains("CONSENT=YES+")
    }

    def "onRequest applies OAuth token to PLAYER_URL and onContextClose cleans up OAUTH_CLIENT_TYPE_CONTEXT_ATTRIBUTE"() {
        given:
        def oauthHandler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def token = new OauthToken(OauthClient.TV, "RT_1")
        token.setAccessToken("AT_1", "Bearer", System.currentTimeMillis() + 60000L)
        oauthHandler.clientTokens.computeIfAbsent(OauthClient.TV, { new ArrayList<>() }).add(token)

        def filter = new YoutubeHttpContextFilter(Mock(YoutubeAccessTokenTracker), oauthHandler)

        def context = HttpClientContext.create()
        context.setAttribute(OauthConstants.OAUTH_CLIENT_TYPE_CONTEXT_ATTRIBUTE, OauthClient.TV)

        def searchReq = new HttpPost(Client.SEARCH_URL)
        def playerReq = new HttpPost(Client.PLAYER_URL)

        when: "a non-player request runs first, followed by a player request"
        filter.onRequest(context, searchReq, false)
        filter.onRequest(context, playerReq, false)

        then: "Authorization is only applied to PLAYER_URL"
        searchReq.getFirstHeader("Authorization") == null
        playerReq.getFirstHeader("Authorization")?.value == "Bearer AT_1"

        when: "context closes"
        filter.onContextClose(context)

        then: "OAUTH_CLIENT_TYPE_CONTEXT_ATTRIBUTE is removed"
        context.getAttribute(OauthConstants.OAUTH_CLIENT_TYPE_CONTEXT_ATTRIBUTE) == null
    }
}
