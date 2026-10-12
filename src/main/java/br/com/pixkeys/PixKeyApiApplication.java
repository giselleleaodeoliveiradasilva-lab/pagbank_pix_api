package br.com.pixkeys;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

import static org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO;

@SpringBootApplication
// Contrato JSON estável para páginas (content + page{size, number, totalElements, totalPages}),
// em vez de serializar o PageImpl diretamente.
@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)
public class PixKeyApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PixKeyApiApplication.class, args);
    }
}