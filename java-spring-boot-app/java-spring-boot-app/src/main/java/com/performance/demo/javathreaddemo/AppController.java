package com.performance.demo.javathreaddemo;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.http.ResponseEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

@RestController
public class AppController {

    // --- Common / Baseline Endpoints ---

    @GetMapping("/api/fast")
    public String fastEndpoint() {
        return "Hello from Java Fast! Response time: " + System.currentTimeMillis();
    }

    // --- Issue 1: Infinite Loop / High CPU Usage ---
    private volatile boolean runInfiniteLoop = false; // Flag to control the loop

    @GetMapping("/api/startInfiniteLoop")
    public String startInfiniteLoop() {
        if (!runInfiniteLoop) {
            runInfiniteLoop = true;
            new Thread(() -> {
                System.out.println("Starting infinite loop thread...");
                long counter = 0;
                while (runInfiniteLoop) {
                    counter++; // Keep the CPU busy
                    if (counter % 1_000_000_000L == 0) { // Print occasionally to see it's running
                        System.out.println("Infinite loop running: " + counter);
                    }
                }
                System.out.println("Infinite loop thread stopped.");
            }).start();
            return "Infinite loop started on a new thread. Hit /api/infiniteLoop to trigger.";
        }
        return "Infinite loop already running.";
    }

    @GetMapping("/api/stopInfiniteLoop")
    public String stopInfiniteLoop() {
        runInfiniteLoop = false;
        return "Infinite loop stopped.";
    }

    @GetMapping("/api/infiniteLoop")
    public String infiniteLoopEndpoint() {
        if (runInfiniteLoop) {
            // This endpoint just demonstrates that the CPU is busy
            return "Attempted to hit infinite loop. Check server CPU.";
        }
        return "Infinite loop is not active. Use /api/startInfiniteLoop first.";
    }


    // --- Issue 2: Deadlock ---
    private final Object lock1 = new Object();
    private final Object lock2 = new Object();

    @GetMapping("/api/deadlock")
    public String createDeadlock() {
        new Thread(() -> {
            synchronized (lock1) {
                System.out.println("Thread 1: Holding lock 1...");
                try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                System.out.println("Thread 1: Waiting for lock 2...");
                synchronized (lock2) {
                    System.out.println("Thread 1: Holding lock 1 & 2");
                }
            }
        }).start();

        new Thread(() -> {
            synchronized (lock2) {
                System.out.println("Thread 2: Holding lock 2...");
                try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                System.out.println("Thread 2: Waiting for lock 1...");
                synchronized (lock1) {
                    System.out.println("Thread 2: Holding lock 2 & 1");
                }
            }
        }).start();

        return "Deadlock scenario initiated. Check server logs and thread dumps. Multiple calls will cause threads to block.";
    }


    // --- Issue 3: Blocked Threads Waiting on External Resource (Simulated) ---
    @GetMapping("/api/slowExternalCall")
    public String slowExternalCall(@RequestParam(defaultValue = "5000") long delayMillis) throws InterruptedException {
        System.out.println("Simulating slow external call for " + delayMillis + "ms");
        Thread.sleep(delayMillis); // Simulate I/O wait
        return "Completed slow external call after " + delayMillis + "ms.";
    }


    // --- Issue 4: Connection Pool Exhaustion (Simulated) ---
    // In a real app, this would be a database connection. Here, we simulate by holding threads
    private static final int MAX_CONNECTIONS = 5;
    private static final List<Thread> heldConnections = new ArrayList<>();
    private static final Lock poolLock = new ReentrantLock(); // To protect heldConnections list

    @GetMapping("/api/acquireConnection")
    public ResponseEntity<String> acquireConnection(@RequestParam(defaultValue = "10000") long holdTimeMillis) {
        poolLock.lock(); // Protect access to the list
        try {
            if (heldConnections.size() >= MAX_CONNECTIONS) {
                return ResponseEntity.status(503).body("Connection pool exhausted. Max " + MAX_CONNECTIONS + " connections.");
            }
            Thread currentThread = Thread.currentThread();
            heldConnections.add(currentThread);
            System.out.println("Acquired connection. Total held: " + heldConnections.size());
            // Release connection after holdTimeMillis in a new thread
            new Thread(() -> {
                try {
                    Thread.sleep(holdTimeMillis);
                } catch (InterruptedException e) {
                    currentThread.interrupt();
                } finally {
                    releaseConnection(currentThread);
                }
            }).start();
            return ResponseEntity.ok("Connection acquired for " + holdTimeMillis + "ms.");
        } finally {
            poolLock.unlock();
        }
    }

    private void releaseConnection(Thread threadToRelease) {
        poolLock.lock();
        try {
            heldConnections.remove(threadToRelease);
            System.out.println("Released connection. Total held: " + heldConnections.size());
        } finally {
            poolLock.unlock();
        }
    }

    @GetMapping("/api/releaseAllConnections")
    public String releaseAllConnections() {
        poolLock.lock();
        try {
            heldConnections.clear();
            System.out.println("All connections released manually.");
            return "All connections released.";
        } finally {
            poolLock.unlock();
        }
    }

    @GetMapping("/api/heldConnections")
    public String getHeldConnectionsCount() {
        return "Currently held connections: " + heldConnections.size() + "/" + MAX_CONNECTIONS;
    }
}