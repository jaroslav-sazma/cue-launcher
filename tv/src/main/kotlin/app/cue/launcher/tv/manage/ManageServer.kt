package app.cue.launcher.tv.manage

import android.util.Log
import java.io.IOException
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

// The listener phones connect to. It exists only between start() and stop(), which the home screen
// calls on its start and its stop; stop closes the listener and every connection with it, so
// nothing is left that could take a phone's request while the screen is away. It binds every
// interface, loopback included, on the port it had last time when that is free, else on any.
class ManageServer(
    private val host: ManageHost,
    private val onBound: (port: Int?) -> Unit,
) {

    private val lock = Any()
    private var listener: ServerSocket? = null
    private var thread: Thread? = null
    private val connections = HashMap<Socket, String?>()

    // preferredPort is read on the listener's thread.
    fun start(preferredPort: () -> Int?) {
        synchronized(lock) {
            if (thread != null) return
            thread = Thread({ serve(preferredPort) }, THREAD_NAME).apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        val (closing, open) = synchronized(lock) {
            val closing = listener
            val open = connections.keys.toList()
            listener = null
            thread = null
            connections.clear()
            closing to open
        }
        closing?.closeQuietly()
        open.forEach { it.closeQuietly() }
    }

    // Removing a phone ends its connections at once rather than at their next request: each is tagged
    // as soon as its handshake names the phone, before it checks that the phone is still paired.
    fun drop(pairId: String) {
        val dropped = synchronized(lock) { connections.filterValues { it == pairId }.keys.toList() }
        dropped.forEach { it.closeQuietly() }
    }

    private fun serve(preferredPort: () -> Int?) {
        val socket = try {
            bind(preferredPort())
        } catch (failure: IOException) {
            Log.w(TAG, "The listener could not bind: ${failure.javaClass.simpleName}")
            synchronized(lock) { if (thread === Thread.currentThread()) thread = null }
            return
        }
        val current = synchronized(lock) {
            (thread === Thread.currentThread()).also { if (it) listener = socket }
        }
        if (!current) {
            socket.closeQuietly()
            return
        }
        Log.i(TAG, "Listening on ${socket.localPort}")
        onBound(socket.localPort)
        try {
            while (true) accept(socket.accept())
        } catch (_: IOException) {
            // stop() closed the listener.
        } finally {
            socket.closeQuietly()
            // A listener started since has reported its own port already.
            val last = synchronized(lock) {
                if (thread === Thread.currentThread()) {
                    thread = null
                    listener = null
                }
                thread == null
            }
            if (last) onBound(null)
            Log.i(TAG, "Stopped listening")
        }
    }

    private fun bind(preferredPort: Int?): ServerSocket {
        preferredPort?.let { port ->
            try {
                return ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port), BACKLOG)
                }
            } catch (_: BindException) {
                Log.i(TAG, "Port $port is taken; binding another")
            }
        }
        return ServerSocket(0, BACKLOG)
    }

    private fun accept(socket: Socket) {
        val admitted = synchronized(lock) {
            (listener != null && connections.size < MAX_CONNECTIONS).also { if (it) connections[socket] = null }
        }
        if (!admitted) {
            socket.closeQuietly()
            return
        }
        Thread({ handle(socket) }, "$THREAD_NAME-link").apply {
            isDaemon = true
            start()
        }
    }

    // Trap: this thread is the process's; whatever a phone sends must end its connection, never the
    // launcher.
    @Suppress("TooGenericExceptionCaught")
    private fun handle(socket: Socket) {
        // Untagged once stop() let go of the socket, which it closed.
        val connection = ManageConnection(
            host,
            tag = { pairId ->
                synchronized(lock) { (socket in connections).also { if (it) connections[socket] = pairId } }
            },
        )
        try {
            socket.tcpNoDelay = true
            connection.run(socket.getInputStream(), socket.getOutputStream()) { socket.soTimeout = it }
        } catch (failure: IOException) {
            Log.i(TAG, "A connection ended: ${failure.javaClass.simpleName}")
        } catch (failure: RuntimeException) {
            Log.w(TAG, "A connection failed: ${failure.javaClass.simpleName}")
        } finally {
            synchronized(lock) { connections.remove(socket) }
            socket.closeQuietly()
        }
    }

    private companion object {
        const val TAG = "CueTvManage"
        const val THREAD_NAME = "CueTvManage"
        const val BACKLOG = 4
        const val MAX_CONNECTIONS = 4
    }
}

private fun java.io.Closeable.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // Closing is all that was wanted.
    }
}
