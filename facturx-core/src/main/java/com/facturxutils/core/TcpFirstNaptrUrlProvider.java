package com.facturxutils.core;

import com.helger.dns.naptr.ENaptrLookupStatus;
import com.helger.dns.naptr.NaptrLookup;
import com.helger.dns.naptr.NaptrLookup.ELookupNetworkMode;
import com.helger.dns.naptr.NaptrLookupResult;
import com.helger.dns.naptr.NaptrResolver;
import com.helger.peppolid.IParticipantIdentifier;
import com.helger.smpclient.url.SMPDNSResolutionException;
import com.helger.smpclient.url.SMPDNSResolutionException.EErrorCode;
import com.helger.smpclient.url.dns.PeppolNaptrURLProvider;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Objects;
import org.xbill.DNS.Name;
import org.xbill.DNS.TextParseException;

/**
 * The Peppol SMP discovery of {@link PeppolNaptrURLProvider}, with the NAPTR query sent over TCP
 * first.
 *
 * <p>dnsjava sends a UDP query from a socket that it binds explicitly to the wildcard address.
 * Windows treats that bind as a program that listens for inbound traffic, so Windows Defender
 * Firewall asks whether to allow the application on public and private networks. A DNS query over
 * TCP is an outbound connection only, and Windows does not ask. If the TCP query fails for a
 * technical reason (a network that does not allow DNS over TCP), the same lookup is repeated with
 * the library's default UDP-then-TCP behavior, so the lookup keeps working there and only that
 * network shows the prompt. A name that does not exist is an answer, not a failure, and is never
 * retried.
 *
 * <p>Every call queries the network; nothing is cached.
 */
final class TcpFirstNaptrUrlProvider extends PeppolNaptrURLProvider {
    /** A dead TCP port must not delay the UDP retry for long. */
    private static final Duration TCP_TIMEOUT = Duration.ofSeconds(4);
    private static final int TCP_RETRIES = 1;
    private static final int DEFAULT_RETRIES = 2;

    /** One NAPTR query of a domain name in a network mode. */
    @FunctionalInterface
    interface NaptrQuery {
        NaptrLookupResult run(Name domainName, ELookupNetworkMode mode);
    }

    private final NaptrQuery query;

    TcpFirstNaptrUrlProvider() {
        super();
        this.query = this::helgerQuery;
    }

    TcpFirstNaptrUrlProvider(NaptrQuery query) {
        super();
        this.query = Objects.requireNonNull(query, "query");
    }

    @Override
    public URI getSMPURIOfParticipant(IParticipantIdentifier participantId, String dnsZone)
        throws SMPDNSResolutionException {
        Objects.requireNonNull(participantId, "participantId");
        String dnsName = getDNSNameOfParticipant(participantId, dnsZone);
        String serviceName = getNAPTRServiceName();

        NaptrLookupResult result;
        try {
            Name domainName = Name.fromString(dnsName, Name.root);
            result = query.run(domainName, ELookupNetworkMode.TCP);
            if (result.isTechnicalFailure()) {
                result = query.run(domainName, ELookupNetworkMode.UDP_TCP);
            }
        } catch (TextParseException e) {
            throw new SMPDNSResolutionException(EErrorCode.DOMAIN_NAME_SYNTAX_ERROR,
                "Failed to parse DNS name '" + dnsName + "'", e);
        }

        ENaptrLookupStatus status = result.getStatus();
        if (status.isDnsSecValidationFailed()) {
            throw new SMPDNSResolutionException(EErrorCode.DNSSEC_VALIDATION_FAILED,
                "DNSSEC validation failed for '" + dnsName + "' (" + result.getDnsSecStatus() + "): "
                    + result.getErrorMessage());
        }
        if (result.isTechnicalFailure()) {
            throw new SMPDNSResolutionException(EErrorCode.DNS_TECHNICAL_FAILURE,
                "DNS technical failure for '" + dnsName + "' (" + status + "): " + result.getErrorMessage());
        }
        if (!result.isSuccess()) {
            throw new SMPDNSResolutionException(EErrorCode.PARTICIPANT_NOT_REGISTERED,
                "No NAPTR record found for '" + dnsName + "' (" + status + ")");
        }

        String resolved = NaptrResolver.builder()
            .domainName(dnsName)
            .naptrRecords(result.getRecords())
            .serviceName(serviceName)
            .build()
            .resolveUNAPTR();
        if (resolved == null) {
            throw new SMPDNSResolutionException(EErrorCode.NO_MATCHING_SMP_SERVICE,
                "No matching SMP service found for '" + dnsName + "' with service name '" + serviceName + "'");
        }
        try {
            return new URI(resolved);
        } catch (URISyntaxException e) {
            throw new SMPDNSResolutionException(EErrorCode.RESOLVED_URI_SYNTAX_ERROR,
                "Resolved SMP URI is not valid: '" + resolved + "'", e);
        }
    }

    private NaptrLookupResult helgerQuery(Name domainName, ELookupNetworkMode mode) {
        NaptrLookup.NaptrLookupBuilder builder = NaptrLookup.builder()
            .domainName(domainName)
            .customDNSServers(customDNSServers())
            .debugMode(isUseNaptrDebug())
            .dnsSecValidation(isDnsSecValidation())
            .lookupMode(mode);
        if (mode == ELookupNetworkMode.TCP) {
            builder.maxRetries(TCP_RETRIES).timeout(TCP_TIMEOUT);
        } else {
            builder.maxRetries(DEFAULT_RETRIES);
        }
        return builder.build().lookupResult();
    }
}
