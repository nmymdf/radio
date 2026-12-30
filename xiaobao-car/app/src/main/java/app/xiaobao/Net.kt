package app.xiaobao

import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

/** 只讓系統幫忙存大約一秒的聲音。存太多的話，網路慢時小寶不知道其實還沒送出去。 */
object Net : SocketFactory() {
    private fun s() = Socket().apply { try { sendBufferSize = 48 * 1024 } catch (e: Throwable) {} }
    override fun createSocket(): Socket = s()
    override fun createSocket(h: String, p: Int): Socket = s().apply { connect(java.net.InetSocketAddress(h, p)) }
    override fun createSocket(h: String, p: Int, l: InetAddress?, lp: Int): Socket = s().apply { bind(java.net.InetSocketAddress(l, lp)); connect(java.net.InetSocketAddress(h, p)) }
    override fun createSocket(h: InetAddress, p: Int): Socket = s().apply { connect(java.net.InetSocketAddress(h, p)) }
    override fun createSocket(h: InetAddress, p: Int, l: InetAddress?, lp: Int): Socket = s().apply { bind(java.net.InetSocketAddress(l, lp)); connect(java.net.InetSocketAddress(h, p)) }
}
