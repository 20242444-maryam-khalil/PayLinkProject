package paylink;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PayLinkApplication {

  public static void main(String[] args) {
    SpringApplication.run(PayLinkApplication.class, args);
  }
}
