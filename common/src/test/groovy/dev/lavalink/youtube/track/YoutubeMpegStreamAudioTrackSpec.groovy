package dev.lavalink.youtube.track

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase
import org.apache.hc.client5.http.protocol.HttpClientContext
import org.apache.hc.core5.http.ClassicHttpResponse
import org.apache.hc.core5.http.HttpEntity
import spock.lang.Specification

class YoutubeMpegStreamAudioTrackSpec extends Specification {

    def "appends rn=0 and skips range parameter for live streams without rn"() {
        given:
        def capturedUri = null
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
            execute(_ as HttpUriRequestBase) >> { HttpUriRequestBase req ->
                capturedUri = req.getUri().toString()
                def response = Mock(ClassicHttpResponse)
                def entity = Mock(HttpEntity)
                response.getCode() >> 200
                response.getEntity() >> entity
                entity.getContent() >> new ByteArrayInputStream(new byte[0])
                return response
            }
        }
        def trackInfo = new AudioTrackInfo("Live Title", "Live Author", Long.MAX_VALUE, "liveId123", true, "https://www.youtube.com/watch?v=liveId123")
        def signedUrl = new URI("https://manifest.googlevideo.com/videoplayback?noclen=1&live=1")

        when:
        new YoutubeMpegStreamAudioTrack(trackInfo, httpInterface, signedUrl)

        then:
        capturedUri != null
        capturedUri.contains("rn=0")
        !capturedUri.contains("range=")
    }

    def "preserves existing rn parameter for live streams"() {
        given:
        def capturedUri = null
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
            execute(_ as HttpUriRequestBase) >> { HttpUriRequestBase req ->
                capturedUri = req.getUri().toString()
                def response = Mock(ClassicHttpResponse)
                def entity = Mock(HttpEntity)
                response.getCode() >> 200
                response.getEntity() >> entity
                entity.getContent() >> new ByteArrayInputStream(new byte[0])
                return response
            }
        }
        def trackInfo = new AudioTrackInfo("Live Title", "Live Author", Long.MAX_VALUE, "liveId123", true, "https://www.youtube.com/watch?v=liveId123")
        def signedUrl = new URI("https://manifest.googlevideo.com/videoplayback?noclen=1&live=1&rn=5")

        when:
        new YoutubeMpegStreamAudioTrack(trackInfo, httpInterface, signedUrl)

        then:
        capturedUri != null
        capturedUri.contains("rn=5")
        !capturedUri.contains("rn=0")
        !capturedUri.contains("range=")
    }

    def "does not append rn=0 for non-stream tracks"() {
        given:
        def capturedUri = null
        def httpInterface = Mock(HttpInterface) {
            getContext() >> HttpClientContext.create()
            execute(_ as HttpUriRequestBase) >> { HttpUriRequestBase req ->
                capturedUri = req.getUri().toString()
                def response = Mock(ClassicHttpResponse)
                def entity = Mock(HttpEntity)
                response.getCode() >> 200
                response.getEntity() >> entity
                entity.getContent() >> new ByteArrayInputStream(new byte[0])
                return response
            }
        }
        def trackInfo = new AudioTrackInfo("VOD Title", "VOD Author", 60000L, "vodId123", false, "https://www.youtube.com/watch?v=vodId123")
        def signedUrl = new URI("https://manifest.googlevideo.com/videoplayback?expire=123")

        when:
        new YoutubeMpegStreamAudioTrack(trackInfo, httpInterface, signedUrl)

        then:
        capturedUri != null
        !capturedUri.contains("rn=")
        capturedUri.contains("range=0-")
    }
}
