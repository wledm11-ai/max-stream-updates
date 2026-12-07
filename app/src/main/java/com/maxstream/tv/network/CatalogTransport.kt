package com.maxstream.tv.network

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Streaming
import retrofit2.http.Url
import java.io.FilterReader
import java.io.IOException
import java.io.Reader
import java.math.BigDecimal

/** Only authored messages reach the UI. Never attach an exception containing a credential-bearing URL. */
class CatalogException(message: String, val retryable: Boolean = false) : IOException(bilingualError(message))

private fun bilingualError(message: String): String {
    val arabic = when (message) {
        "Unable to connect. Check the address and your network connection." -> "تعذر الاتصال. تحقق من العنوان واتصال الشبكة."
        "Access was denied. Check your subscription credentials.", "Login was rejected. Check the username and password." -> "تم رفض تسجيل الدخول. تحقق من اسم المستخدم وكلمة المرور."
        "This subscription is inactive or expired.", "This subscription has expired." -> "الاشتراك غير نشط أو انتهت صلاحيته."
        "Enter a complete HTTP or HTTPS server address." -> "أدخل عنوان الخادم كاملاً يبدأ بـ http:// أو https://."
        "Enter a complete HTTP or HTTPS playlist URL." -> "أدخل رابط قائمة M3U كاملاً يبدأ بـ http:// أو https://."
        "Enter the username and password." -> "أدخل اسم المستخدم وكلمة المرور."
        "Enter a subscription name." -> "أدخل اسم الاشتراك."
        "The server address must not contain credentials, query parameters, or a fragment." -> "أدخل عنوان الخادم فقط دون بيانات دخول أو معاملات إضافية."
        "The playlist contains no supported HTTP or HTTPS streams." -> "لا تحتوي القائمة على روابط بث HTTP أو HTTPS مدعومة."
        "This subscription no longer exists." -> "هذا الاشتراك لم يعد موجوداً."
        "Select an episode to play this series." -> "اختر حلقة لتشغيل هذا المسلسل."
        "The provider is rate limiting requests. Please try again later." -> "حدّ المزود من عدد الطلبات. حاول لاحقاً."
        "The provider did not return a catalog list.", "The provider response could not be read or has an unsupported format." -> "تعذر قراءة استجابة المزود أو أن تنسيقها غير مدعوم."
        "The server did not return Xtream account information." -> "لم يُرجع الخادم معلومات حساب Xtream صالحة."
        else -> "تعذر إتمام العملية. تحقق من الإعدادات واتصال الشبكة."
    }
    return "$arabic\n$message"
}

internal interface CatalogApi {
    @GET
    @Streaming
    @Headers("Cache-Control: no-store")
    suspend fun get(@Url url: HttpUrl): Response<ResponseBody>
}

internal class CatalogTransport(client: OkHttpClient) {
    val gson: Gson = GsonBuilder().disableHtmlEscaping().create()
    // The API returns raw bodies deliberately: provider IDs are often strings, numbers, null, or booleans.
    private val api = Retrofit.Builder()
        .baseUrl("https://localhost/")
        .client(client.newBuilder().cache(null).eventListener(EventListener.NONE).apply {
            // Do not allow an injected standard logging interceptor to print passwords, M3U tokens, or API keys.
            interceptors().removeAll { it.javaClass.name.contains("logging", ignoreCase = true) }
            networkInterceptors().removeAll { it.javaClass.name.contains("logging", ignoreCase = true) }
        }.build())
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build().create(CatalogApi::class.java)

    suspend fun <T> read(url: HttpUrl, block: (Reader, HttpUrl, () -> Unit) -> T): T {
        val response = try { api.get(url) } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            throw CatalogException("Unable to connect. Check the address and your network connection.", retryable = true)
        }
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            response.body()?.close()
            throw CatalogException(when (response.code()) {
                401, 403 -> "Access was denied. Check your subscription credentials."
                404 -> "The requested subscription endpoint was not found."
                429 -> "The provider is rate limiting requests. Please try again later."
                else -> "The provider returned an HTTP error (${response.code()})."
            }, retryable = response.code() == 429 || response.code() == 408 || response.code() >= 500)
        }
        val body = response.body() ?: throw CatalogException("The provider returned an empty response.")
        val context = currentCoroutineContext()
        return coroutineScope {
            // Retrofit's streaming call completes at headers. Explicitly close its body if the caller cancels
            // while a subsequent socket read is blocked; cancellation must never become a generic error.
            val cancellationGuard = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { body.close() }
            }
            try {
                body.use {
                    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                    // Stream directly from the Okio response source, never body.string()/readText().
                    body.source().inputStream().reader(charset).use { reader ->
                        block(reader, response.raw().request.url) { context.ensureActive() }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: CatalogException) {
                context.ensureActive()
                throw error
            } catch (error: Exception) {
                context.ensureActive()
                throw CatalogException("The provider response could not be read or has an unsupported format.",
                    retryable = error is java.net.SocketException || error is java.io.InterruptedIOException || error is java.io.EOFException)
            } finally {
                cancellationGuard.cancel()
                body.close()
            }
        }
    }

    suspend fun objectResponse(url: HttpUrl, maxCharacters: Long = 8L * 1024 * 1024): JsonObject =
        read(url) { input, _, check ->
            check()
            val root = JsonParser.parseReader(JsonReader(LimitedReader(input, maxCharacters)).apply { isLenient = true })
            check()
            if (!root.isJsonObject) throw CatalogException("The provider returned an invalid detail response.")
            root.asJsonObject
        }

    suspend fun rows(url: HttpUrl, onRow: (JsonObject) -> Unit): Int = read(url) { input, _, check ->
        SafeJson.readRows(JsonReader(input).apply { isLenient = true }, check, onRow)
    }
}

/** Safe, explicit extraction rather than brittle DTO coercion or unchecked getAsInt/getAsString calls. */
internal object SafeJson {
    fun text(value: JsonElement?): String {
        if (value == null || value.isJsonNull || !value.isJsonPrimitive) return ""
        return try { value.asString.trim().takeUnless { it.equals("null", true) }.orEmpty() } catch (_: Exception) { "" }
    }
    fun text(obj: JsonObject?, vararg keys: String): String = keys.firstNotNullOfOrNull {
        text(obj?.get(it)).takeIf(String::isNotBlank)
    }.orEmpty()

    /** Keep numeric IDs exact, including IDs larger than Double's integer precision. */
    fun id(value: JsonElement?): String {
        if (value == null || !value.isJsonPrimitive) return ""
        val primitive = value.asJsonPrimitive
        if (primitive.isBoolean) return ""
        val raw = text(value)
        return if (primitive.isNumber) try { BigDecimal(raw).stripTrailingZeros().toPlainString() } catch (_: Exception) { "" }
        else raw
    }
    fun id(obj: JsonObject?, vararg keys: String): String = keys.firstNotNullOfOrNull {
        id(obj?.get(it)).takeIf(String::isNotBlank)
    }.orEmpty()
    fun number(obj: JsonObject?, vararg keys: String): Double = keys.firstNotNullOfOrNull {
        text(obj?.get(it)).toDoubleOrNull()?.takeIf(Double::isFinite)
    } ?: 0.0
    fun integer(obj: JsonObject?, vararg keys: String): Int = keys.firstNotNullOfOrNull {
        val raw = text(obj?.get(it))
        raw.toIntOrNull() ?: raw.toDoubleOrNull()?.takeIf { number ->
            number.isFinite() && number >= Int.MIN_VALUE && number <= Int.MAX_VALUE && number % 1.0 == 0.0
        }?.toInt()
    } ?: 0
    fun bool(value: JsonElement?): Boolean = text(value).let { it.equals("true", true) || it.equals("yes", true) || it.toDoubleOrNull() == 1.0 }
    fun obj(parent: JsonObject?, name: String): JsonObject? = parent?.get(name)?.takeIf { it.isJsonObject }?.asJsonObject
    fun strings(value: JsonElement?): List<String> = when {
        value == null || value.isJsonNull -> emptyList()
        value.isJsonArray -> value.asJsonArray.mapNotNull { text(it).takeIf(String::isNotBlank) }
        value.isJsonPrimitive -> listOfNotNull(text(value).takeIf(String::isNotBlank))
        else -> emptyList()
    }

    /** Read one record at a time. Even a hundred-thousand-row Xtream list has no whole-response JSON tree. */
    fun readRows(reader: JsonReader, check: () -> Unit, onRow: (JsonObject) -> Unit): Int {
        var count = 0
        fun row(fallbackId: String = "") {
            check()
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                val objectValue = JsonParser.parseReader(reader).asJsonObject
                if (fallbackId.isNotEmpty() && !objectValue.has("id")) objectValue.addProperty("id", fallbackId)
                onRow(objectValue)
                count++
            } else reader.skipValue()
        }
        fun array() {
            reader.beginArray()
            while (reader.hasNext()) row()
            reader.endArray()
        }
        when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> array()
            JsonToken.NULL -> reader.nextNull()
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                var supported = false
                var fields = 0
                while (reader.hasNext()) {
                    check()
                    val name = reader.nextName()
                    fields++
                    when {
                        name in listOf("data", "results", "items", "streams", "categories") && reader.peek() == JsonToken.BEGIN_ARRAY -> {
                            supported = true; array()
                        }
                        name.all(Char::isDigit) && name.isNotEmpty() && reader.peek() == JsonToken.BEGIN_OBJECT -> {
                            supported = true; row(name)
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                if (fields > 0 && !supported) throw CatalogException("The provider did not return a catalog list.")
            }
            else -> throw CatalogException("The provider did not return a catalog list.")
        }
        check()
        if (reader.peek() != JsonToken.END_DOCUMENT) throw CatalogException("The catalog response contains unexpected trailing data.")
        return count
    }
}

private class LimitedReader(reader: Reader, private val limit: Long) : FilterReader(reader) {
    private var consumed = 0L
    override fun read(): Int {
        val value = super.read()
        if (value >= 0) consumed++
        checkLimit()
        return value
    }
    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        val result = super.read(buffer, offset, length)
        if (result > 0) consumed += result
        checkLimit()
        return result
    }
    private fun checkLimit() {
        if (consumed > limit) throw CatalogException("The provider detail response exceeds the supported size.")
    }
}
