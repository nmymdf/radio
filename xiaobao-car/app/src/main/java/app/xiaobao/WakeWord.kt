package app.xiaobao

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/** 在車機裡面自己聽「小寶小寶」「Hi BoBo」（和平板小寶 2.8 同一套）。不上網，聽過的聲音不存也不傳。 */
class WakeWord(c: Context, sens: String) {
    private val kws = KeywordSpotter(c.assets, KeywordSpotterConfig(
        featConfig = FeatureConfig(16000, 80, 0f),
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig("kws/encoder.onnx", "kws/decoder.onnx", "kws/joiner.onnx"),
            // 只用一個核心：兩個核心要互相等，總共反而多花將近三倍力氣，YouTube 在播時就跟不上
            tokens = "kws/tokens.txt", numThreads = 1),
        maxActivePaths = 10,
        keywordsFile = "kws/$sens.txt"))
    private var stream: OnlineStream = kws.createStream()

    var word = ""; private set          // 剛才聽到的是哪個名字
    fun feed(x: FloatArray): Boolean {
        stream.acceptWaveform(x, 16000)
        var hit = false
        while (kws.isReady(stream)) {
            kws.decode(stream)
            val k = kws.getResult(stream).keyword
            if (k.isNotBlank()) { if (k != "ok") { word = k; hit = true }; kws.reset(stream) }
        }
        return hit
    }

    fun restart() { stream.release(); stream = kws.createStream() }
    fun release() { stream.release(); kws.release() }
}
