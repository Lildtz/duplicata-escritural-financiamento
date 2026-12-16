package br.com.duplicataescritural.signataria;

import java.util.Arrays;

import br.com.duplicataescritural.migracao.MigracaoSignataria;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SignatariaApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "migrar".equals(args[0])) {
            MigracaoSignataria.executar(Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        SpringApplication.run(SignatariaApplication.class, args);
    }
}
