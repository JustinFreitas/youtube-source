package dev.lavalink.youtube.oauth

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterfaceManager
import org.apache.hc.client5.http.classic.methods.HttpPost
import org.apache.hc.client5.http.protocol.HttpClientContext
import org.apache.hc.core5.http.ClassicHttpRequest
import org.apache.hc.core5.http.ClassicHttpResponse
import org.apache.hc.core5.http.HttpEntity
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class YoutubeOauth2HandlerSpec extends Specification {

    private ClassicHttpResponse tokenResponse(String body) {
        def bytes = body.getBytes(StandardCharsets.UTF_8)
        def response = Mock(ClassicHttpResponse)
        def entity = Mock(HttpEntity)
        response.getCode() >> 200
        response.getEntity() >> entity
        entity.getContent() >> new ByteArrayInputStream(bytes)
        entity.getContentLength() >> bytes.length
        return response
    }

    def "updateTokens applies access token, token type, and expiry to OauthToken"() {
        given:
        def handler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def token = new OauthToken(OauthClient.TV, "RT1")

        when:
        handler.updateTokens(token, JsonBrowser.parse(
            '{"token_type":"Bearer","access_token":"AT1","refresh_token":"RT1","expires_in":3600}'
        ))

        then:
        token.isValid()
        token.getAccessToken() == "AT1"
        token.getTokenType() == "Bearer"
        token.getRefreshToken() == "RT1"
    }

    def "addRefreshToken refreshes immediately and rejects duplicate refresh tokens"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def handler = new YoutubeOauth2Handler(manager)

        when:
        boolean firstAdded = handler.addRefreshToken(OauthClient.TV, "RT_DUP")
        boolean secondAdded = handler.addRefreshToken(OauthClient.TV, "RT_DUP")

        then:
        1 * httpInterface.execute(_ as HttpPost) >> tokenResponse(
            '{"token_type":"Bearer","access_token":"AT_1","expires_in":3600}'
        )
        firstAdded
        !secondAdded
        handler.getTokens(OauthClient.TV).size() == 1
        handler.getTokens(OauthClient.TV)[0].isValid()
    }

    def "refreshAccessToken is a no-op when not forced and not yet due"() {
        given:
        def manager = Mock(HttpInterfaceManager)
        def handler = new YoutubeOauth2Handler(manager)
        def token = new OauthToken(OauthClient.TV, "RT1")
        token.setAccessToken("AT1", "Bearer", System.currentTimeMillis() + 60000L)

        when:
        handler.refreshAccessToken(token, false)

        then:
        0 * manager.getInterface()
    }

    def "refreshAccessToken throws when the response contains an error"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def handler = new YoutubeOauth2Handler(manager)
        def token = new OauthToken(OauthClient.TV, "RT1")

        when:
        handler.refreshAccessToken(token, true)

        then:
        1 * httpInterface.execute(_ as HttpPost) >> tokenResponse('{"error":"invalid_grant"}')
        thrown(RuntimeException)
        !token.isValid()
    }

    def "applyToken does nothing when no tokens are registered for client"() {
        given:
        def handler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def request = Mock(ClassicHttpRequest)

        when:
        handler.applyToken(request, OauthClient.TV)

        then:
        0 * request.setHeader(*_)
    }

    def "applyToken sets Authorization header when token is valid"() {
        given:
        def handler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def token = new OauthToken(OauthClient.TV, "RT1")
        token.setAccessToken("AT1", "Bearer", System.currentTimeMillis() + 60000L)
        handler.clientTokens.computeIfAbsent(OauthClient.TV, { new ArrayList<>() }).add(token)
        def request = Mock(ClassicHttpRequest)

        when:
        handler.applyToken(request, OauthClient.TV)

        then:
        1 * request.setHeader("Authorization", "Bearer AT1")
    }

    def "applyToken refreshes an expired token before setting header"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def handler = new YoutubeOauth2Handler(manager)
        def token = new OauthToken(OauthClient.TV, "RT1")
        handler.clientTokens.computeIfAbsent(OauthClient.TV, { new ArrayList<>() }).add(token)
        def request = Mock(ClassicHttpRequest)

        when:
        handler.applyToken(request, OauthClient.TV)

        then:
        1 * httpInterface.execute(_ as HttpPost) >> tokenResponse(
            '{"token_type":"Bearer","access_token":"AT_NEW","expires_in":3600}'
        )
        1 * request.setHeader("Authorization", "Bearer AT_NEW")
    }

    def "applyToken rotates to next valid token when refresh fails"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def handler = new YoutubeOauth2Handler(manager)
        def failingToken = new OauthToken(OauthClient.TV, "RT_BAD")
        def goodToken = new OauthToken(OauthClient.TV, "RT_GOOD")
        goodToken.setAccessToken("AT_GOOD", "Bearer", System.currentTimeMillis() + 60000L)
        // Dice starts at index 0 and advances to (0 + 1) % 2 == 1 on first roll, so place failingToken at index 1.
        handler.clientTokens.computeIfAbsent(OauthClient.TV, { new ArrayList<>() }).addAll([goodToken, failingToken])
        def request = Mock(ClassicHttpRequest)

        when:
        handler.applyToken(request, OauthClient.TV)

        then:
        1 * httpInterface.execute(_ as HttpPost) >> { throw new IOException("network down") }
        1 * request.setHeader("Authorization", "Bearer AT_GOOD")
        !failingToken.isValid()
    }

    def "applyToken(request, token) always sets Bearer header regardless of internal state"() {
        given:
        def handler = new YoutubeOauth2Handler(Mock(HttpInterfaceManager))
        def request = Mock(ClassicHttpRequest)

        when:
        handler.applyToken(request, "MY_TOKEN")

        then:
        1 * request.setHeader("Authorization", "Bearer MY_TOKEN")
    }

    def "pollForToken exits cleanly and restores interrupt flag on InterruptedException"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        httpInterface.execute(_ as HttpPost) >> tokenResponse('{"error":"authorization_pending"}')
        def handler = new YoutubeOauth2Handler(manager)
        def interruptedFlagRestored = new AtomicBoolean(false)

        when:
        def t = new Thread({
            Thread.currentThread().interrupt()
            handler.pollForToken(OauthClient.TV, "DEV_CODE", 5000L)
            interruptedFlagRestored.set(Thread.currentThread().isInterrupted())
        })
        t.start()
        t.join(2000L)

        then:
        !t.isAlive()
        interruptedFlagRestored.get()
    }

    def "pollForToken sleeps on RuntimeException instead of busy-spinning and succeeds on retry"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def attempts = new AtomicInteger(0)
        httpInterface.execute(_ as HttpPost) >> {
            if (attempts.incrementAndGet() == 1) {
                throw new RuntimeException("transient network error")
            }
            return tokenResponse('{"token_type":"Bearer","access_token":"AT_POLL","refresh_token":"RT_POLL","expires_in":3600}')
        }
        def handler = new YoutubeOauth2Handler(manager)

        when:
        long start = System.currentTimeMillis()
        handler.pollForToken(OauthClient.TV, "DEV_CODE", 60L)
        long elapsed = System.currentTimeMillis() - start

        then:
        attempts.get() == 2
        elapsed >= 45L
    }

    def "pollForToken honors slow_down by increasing polling interval"() {
        given:
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        def attempts = new AtomicInteger(0)
        def handler = new YoutubeOauth2Handler(manager)
        def t = new Thread({
            handler.pollForToken(OauthClient.TV, "DEV_CODE", 10L)
        })
        httpInterface.execute(_ as HttpPost) >> {
            if (attempts.incrementAndGet() == 1) {
                return tokenResponse('{"error":"slow_down"}')
            }
            return tokenResponse('{"token_type":"Bearer","access_token":"AT_SLOW","refresh_token":"RT_SLOW","expires_in":3600}')
        }

        when:
        t.start()
        Thread.sleep(120L)

        then:
        attempts.get() == 1
        t.isAlive()

        cleanup:
        t.interrupt()
        t.join(1000L)
    }

    def "log output redacts raw accessToken and refreshToken values"() {
        given:
        def loggerContext = org.apache.logging.log4j.LogManager.getContext(false) as org.apache.logging.log4j.core.LoggerContext
        def config = loggerContext.configuration
        def messages = new CopyOnWriteArrayList<String>()
        def appender = new org.apache.logging.log4j.core.appender.AbstractAppender(
            "OauthRedactTestAppender", null, org.apache.logging.log4j.core.layout.PatternLayout.createDefaultLayout(), true, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY
        ) {
            @Override
            void append(org.apache.logging.log4j.core.LogEvent event) {
                messages.add(event.message.formattedMessage)
            }
        }
        appender.start()
        def loggerConfig = config.getLoggerConfig(YoutubeOauth2Handler.name)
        def previousLevel = loggerConfig.level
        loggerConfig.setLevel(org.apache.logging.log4j.Level.TRACE)
        loggerConfig.addAppender(appender, org.apache.logging.log4j.Level.TRACE, null)
        loggerContext.updateLoggers()

        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
        }
        def manager = Mock(HttpInterfaceManager) {
            getInterface() >> httpInterface
        }
        httpInterface.execute(_ as HttpPost) >> tokenResponse(
            '{"token_type":"Bearer","access_token":"SUPER_SECRET_ACCESS_TOKEN_999","refresh_token":"SUPER_SECRET_REFRESH_TOKEN_888","expires_in":3600}'
        )
        def handler = new YoutubeOauth2Handler(manager)
        def request = Mock(ClassicHttpRequest)

        when:
        handler.addRefreshToken(OauthClient.TV, "SUPER_SECRET_REFRESH_TOKEN_888")
        handler.applyToken(request, OauthClient.TV)

        then:
        messages.every { !it.contains("SUPER_SECRET_ACCESS_TOKEN_999") && !it.contains("SUPER_SECRET_REFRESH_TOKEN_888") }

        cleanup:
        loggerConfig.removeAppender("OauthRedactTestAppender")
        loggerConfig.setLevel(previousLevel)
        appender.stop()
        loggerContext.updateLoggers()
    }
}
