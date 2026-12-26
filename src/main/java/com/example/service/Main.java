package com.example.service;

import com.example.service.factory.ServerFactory;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class Main {

    public static void main(String[] args) {
        log.info("Starting service.");
        Server server = ServerFactory.createServer();
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Stopping service.");
            server.stopServer();
        }));
    }
}
