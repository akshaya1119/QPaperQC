package com.qpaperqc.backend.infrastructure.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

@Component
public class SesEmailService implements EmailService {

    private final String accessKeyId;
    private final String secretAccessKey;
    private final String region;
    private final String fromAddress;

    // Built lazily on first send, not at startup — an unconfigured/invalid SES region
    // must not prevent the whole application from booting over an unrelated feature.
    private volatile SesV2Client sesClient;

    public SesEmailService(@Value("${aws.ses.access-key-id}") String accessKeyId,
                            @Value("${aws.ses.secret-access-key}") String secretAccessKey,
                            @Value("${aws.ses.region}") String region,
                            @Value("${aws.ses.from-address}") String fromAddress) {
        this.accessKeyId = accessKeyId;
        this.secretAccessKey = secretAccessKey;
        this.region = region;
        this.fromAddress = fromAddress;
    }

    @Override
    public void send(String to, String subject, String body) {
        SendEmailRequest request = SendEmailRequest.builder()
                .fromEmailAddress(fromAddress)
                .destination(Destination.builder().toAddresses(to).build())
                .content(EmailContent.builder()
                        .simple(Message.builder()
                                .subject(Content.builder().data(subject).build())
                                .body(Body.builder().text(Content.builder().data(body).build()).build())
                                .build())
                        .build())
                .build();

        client().sendEmail(request);
    }

    private SesV2Client client() {
        SesV2Client existing = sesClient;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (sesClient == null) {
                sesClient = SesV2Client.builder()
                        .region(Region.of(region))
                        .credentialsProvider(StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
                        .httpClientBuilder(UrlConnectionHttpClient.builder())
                        .build();
            }
            return sesClient;
        }
    }
}
