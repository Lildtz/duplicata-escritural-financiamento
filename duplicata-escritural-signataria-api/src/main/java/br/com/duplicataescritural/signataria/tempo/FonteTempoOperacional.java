package br.com.duplicataescritural.signataria.tempo;

import java.time.Instant;

@FunctionalInterface
public interface FonteTempoOperacional {
    Instant agora();
}
