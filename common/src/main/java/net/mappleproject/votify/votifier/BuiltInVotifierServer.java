package net.mappleproject.votify.votifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Hardened asynchronous TCP server implementing the Votifier v1 and v2 protocols
 * with Java 21 Virtual Threads, adaptive connection caps, per-IP rate limiting, and Slowloris deadlines.
 */
public class BuiltInVotifierServer {

    private final String host;
    private final int configuredPort;
    private final int maxConnections;
    private final int readTimeoutMs;
    private final int totalDeadlineMs;
    private final VotifierProtocolParser parser;
    private final IncomingVoteRateLimiter rateLimiter;
    private final Consumer<VotePacket> voteConsumer;
    private final Consumer<String> infoLogger;
    private final Consumer<String> warnLogger;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService connectionExecutor;
    private ScheduledExecutorService deadlineExecutor;
    private Semaphore connectionLimiter;
    private int boundPort = -1;

    public BuiltInVotifierServer(
            String host,
            int configuredPort,
            int maxConnections,
            int readTimeoutMs,
            int totalDeadlineMs,
            VotifierProtocolParser parser,
            IncomingVoteRateLimiter rateLimiter,
            Consumer<VotePacket> voteConsumer,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger
    ) {
        this.host = (host == null || host.isBlank()) ? "0.0.0.0" : host.trim();
        this.configuredPort = configuredPort;
        this.maxConnections = Math.max(1, maxConnections);
        this.readTimeoutMs = Math.max(200, readTimeoutMs);
        this.totalDeadlineMs = Math.max(this.readTimeoutMs, totalDeadlineMs);
        this.parser = parser;
        this.rateLimiter = rateLimiter;
        this.voteConsumer = voteConsumer;
        this.infoLogger = infoLogger;
        this.warnLogger = warnLogger;
    }

    public static int resolveAdaptiveMaxConnections(String configured) {
        if (configured != null && !configured.isBlank() && !configured.trim().equalsIgnoreCase("auto")) {
            try {
                return Math.max(1, Integer.parseInt(configured.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        int cores = Runtime.getRuntime().availableProcessors();
        return cores <= 2 ? 16 : 32;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            InetAddress bindAddr = InetAddress.getByName(host);
            this.serverSocket = new ServerSocket(configuredPort, 50, bindAddr);
            this.boundPort = serverSocket.getLocalPort();
            this.connectionLimiter = new Semaphore(maxConnections);
            this.connectionExecutor = Executors.newVirtualThreadPerTaskExecutor();
            this.deadlineExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Votify-Votifier-Deadline");
                t.setDaemon(true);
                return t;
            });

            this.acceptThread = new Thread(this::acceptLoop, "Votify-Votifier-Accept");
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();

            String protocols = parser.isAllowV1() ? "Votifier v2 + Votifier v1" : "Votifier v2 only";
            infoLogger.accept("[BuiltInVotifier] Listening on " + host + ":" + boundPort + " (Protocols: " + protocols + ", Max Connections: " + maxConnections + ").");
        } catch (IOException e) {
            running.set(false);
            closeQuietly(serverSocket);
            throw e;
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                if (running.get()) {
                    warnLogger.accept("[BuiltInVotifier] Accept error on port " + boundPort + ": " + e.getMessage());
                }
                break;
            }

            if (!connectionLimiter.tryAcquire()) {
                String remoteIp = extractRemoteIp(socket);
                if (rateLimiter.shouldLogSecurityWarning(remoteIp)) {
                    warnLogger.accept("[Security] Dropped connection from " + remoteIp + ": max concurrent connections reached.");
                }
                closeQuietly(socket);
                continue;
            }

            connectionExecutor.execute(() -> handleConnection(socket));
        }
    }

    private void handleConnection(Socket socket) {
        String remoteIp = extractRemoteIp(socket);
        ScheduledFuture<?> deadlineTask = null;
        try {
            if (!rateLimiter.allowConnection(remoteIp)) {
                rateLimiter.recordRateLimitBlock();
                if (rateLimiter.shouldLogSecurityWarning(remoteIp)) {
                    warnLogger.accept("[Security] Rate-limited connection from " + remoteIp + " on port " + boundPort + ".");
                }
                return;
            }

            socket.setSoTimeout(readTimeoutMs);
            socket.setTcpNoDelay(true);

            deadlineTask = deadlineExecutor.schedule(() -> closeQuietly(socket), totalDeadlineMs, TimeUnit.MILLISECONDS);

            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            String challenge = VotifierProtocolParser.generateChallenge();
            out.write(("VOTIFIER 2 " + challenge + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();

            VotifierProtocolParser.ParseResult result = parser.parseFrame(in, out, challenge, remoteIp);
            if (result.isSuccess()) {
                VotePacket packet = result.packet();
                infoLogger.accept("[Votifier-v" + packet.protocolVersion() + "] Accepted vote from " + remoteIp
                        + " for player '" + packet.username() + "' via service '" + packet.serviceName() + "'.");
                voteConsumer.accept(packet);
            } else {
                if (result.isReplay()) {
                    rateLimiter.recordReplayBlock();
                }
                if (rateLimiter.shouldLogSecurityWarning(remoteIp)) {
                    warnLogger.accept("[Security] Rejected Votifier packet from " + remoteIp + ": " + result.errorReason() + ".");
                }
            }
        } catch (SocketTimeoutException e) {
            if (rateLimiter.shouldLogSecurityWarning(remoteIp)) {
                warnLogger.accept("[Security] Closed timed-out connection from " + remoteIp + " on port " + boundPort + ".");
            }
        } catch (IOException e) {
            if (running.get() && rateLimiter.shouldLogSecurityWarning(remoteIp)) {
                warnLogger.accept("[Security] Closed connection from " + remoteIp + " on port " + boundPort + " (" + e.getMessage() + ").");
            }
        } finally {
            if (deadlineTask != null) {
                deadlineTask.cancel(false);
            }
            closeQuietly(socket);
            connectionLimiter.release();
        }
    }

    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        closeQuietly(serverSocket);
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
        if (deadlineExecutor != null) {
            deadlineExecutor.shutdownNow();
        }
        if (connectionExecutor != null) {
            connectionExecutor.shutdownNow();
        }
        infoLogger.accept("[BuiltInVotifier] Stopped listener on port " + boundPort + ".");
    }

    public boolean isRunning() {
        return running.get();
    }

    public String getHost() {
        return host;
    }

    public int getBoundPort() {
        return boundPort;
    }

    public int getMaxConnections() {
        return maxConnections;
    }

    private static String extractRemoteIp(Socket socket) {
        if (socket == null || socket.getInetAddress() == null) {
            return "unknown";
        }
        return VoteInputValidator.sanitizeAddress(socket.getInetAddress().getHostAddress());
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}
