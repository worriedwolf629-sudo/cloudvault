package com.cloudvault.app.data.remote.drive

import com.cloudvault.app.domain.model.ByteRange
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleDriveRestClientMockServerTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GoogleDriveRestClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/drive/v3").toString()
        val upload = server.url("/upload/drive/v3").toString()
        val token = server.url("/oauth/token").toString()
        client = GoogleDriveRestClient(baseApiUrl = base, baseUploadUrl = upload, tokenUrl = token)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun openDownloadStream_sendsHttpRangeHeader() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody("bcdef"),
        )

        val stream = client.openDownloadStream("tok-1", "file-99", ByteRange(1L, 5L))
        val text = stream.use { it.readBytes().decodeToString() }

        assertEquals("bcdef", text)
        val req = server.takeRequest()
        assertEquals("Bearer tok-1", req.getHeader("Authorization"))
        assertEquals("bytes=1-5", req.getHeader("Range"))
    }

    @Test
    fun getAboutQuota_retriesOn429WithRetryAfterHeader() {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "1")
                .setBody("rate limited"),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"storageQuota":{"limit":"15000000000","usage":"123456"}}"""),
        )

        val about = client.getAboutQuota("tok-1")
        assertEquals("123456", about.storageQuota?.usage)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun refreshAccessToken_postsFormAndParsesToken() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"fresh-access-123","expires_in":3600,"token_type":"Bearer"}"""),
        )

        val response = client.refreshAccessToken("cid", "csec", "rtok")
        assertEquals("fresh-access-123", response.accessToken)
        assertEquals(3600L, response.expiresInSeconds)

        val req = server.takeRequest()
        val body = req.body.readUtf8()
        assertTrue(body.contains("grant_type=refresh_token"))
        assertTrue(body.contains("client_id=cid"))
        assertTrue(body.contains("client_secret=csec"))
        assertTrue(body.contains("refresh_token=rtok"))
    }

    @Test
    fun unauthorizedResponse_setsIsAuthExpired() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Invalid Credentials"))
        var caught: DriveApiException? = null
        try {
            client.getAboutQuota("expired-tok")
        } catch (e: DriveApiException) {
            caught = e
        }
        assertEquals(401, caught?.statusCode)
        assertTrue(caught?.isAuthExpired == true)
    }

    @Test
    fun ensureAppFolder_createsNestedParentAndChildFolders() {
        // Parent lookup returns empty, then parent creation returns root-id
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"root-id","name":"CloudVault"}"""))
        // Child lookup returns empty, then child creation returns thumbs-id with parents:["root-id"]
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"thumbs-id","name":"thumbnails"}"""))

        val folderId = client.ensureAppFolder("tok-1", "CloudVault/thumbnails")
        assertEquals("thumbs-id", folderId)

        server.takeRequest() // root list
        val rootCreate = server.takeRequest().body.readUtf8()
        assertTrue(rootCreate.contains(""""name":"CloudVault""""))
        val childListPath = server.takeRequest().path.orEmpty()
        assertTrue(childListPath.contains("root-id"))
        val childCreate = server.takeRequest().body.readUtf8()
        assertTrue(childCreate.contains(""""name":"thumbnails""""))
        assertTrue(childCreate.contains(""""parents":["root-id"]"""))
    }
}
