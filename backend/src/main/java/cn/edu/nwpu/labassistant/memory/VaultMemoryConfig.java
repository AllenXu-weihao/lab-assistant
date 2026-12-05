package cn.edu.nwpu.labassistant.memory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class VaultMemoryConfig {

    @Bean
    VaultMemory vaultMemory(@Value("${lab.vault-dir:data/vault}") String directory) {
        return new VaultMemory(directory, Clock.system(ZoneId.of("Asia/Shanghai")));
    }
}
