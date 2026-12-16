package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.dns.naptr.ENaptrLookupStatus;
import com.helger.dns.naptr.NaptrLookup.ELookupNetworkMode;
import com.helger.dns.naptr.NaptrLookupResult;
import com.helger.peppolid.IParticipantIdentifier;
import com.helger.peppolid.factory.PeppolIdentifierFactory;
import com.helger.smpclient.url.SMPDNSResolutionException;
import com.helger.smpclient.url.SMPDNSResolutionException.EErrorCode;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.xbill.DNS.DClass;
import org.xbill.DNS.NAPTRRecord;
import org.xbill.DNS.Name;

class TcpFirstNaptrUrlProviderTest {
    private static final String ZONE = "edelivery.tech.ec.europa.eu";
    private static final IParticipantIdentifier PARTICIPANT =
        PeppolIdentifierFactory.INSTANCE.createParticipantIdentifierWithDefaultScheme("0088:9999999999994");

    @Test
    void answersFromTheTcpQueryWithoutSendingUdp() throws Exception {
        List<ELookupNetworkMode> modes = new ArrayList<>();
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) -> {
            modes.add(mode);
            return smpAnswer(name, "https://smp.example.org");
        });

        URI uri = provider.getSMPURIOfParticipant(PARTICIPANT, ZONE);

        assertEquals(URI.create("https://smp.example.org"), uri);
        assertEquals(List.of(ELookupNetworkMode.TCP), modes,
            "A usable TCP answer must be the only query: UDP is what makes Windows ask about the firewall");
    }

    @Test
    void repeatsTheQueryWithUdpOnlyAfterATechnicalFailureOverTcp() throws Exception {
        List<ELookupNetworkMode> modes = new ArrayList<>();
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) -> {
            modes.add(mode);
            return mode == ELookupNetworkMode.TCP
                ? NaptrLookupResult.failure(ENaptrLookupStatus.TRY_AGAIN, "connection refused")
                : smpAnswer(name, "https://smp.example.org/fallback");
        });

        URI uri = provider.getSMPURIOfParticipant(PARTICIPANT, ZONE);

        assertEquals(URI.create("https://smp.example.org/fallback"), uri);
        assertEquals(List.of(ELookupNetworkMode.TCP, ELookupNetworkMode.UDP_TCP), modes);
    }

    @Test
    void reportsATechnicalFailureWhenBothQueriesFail() {
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) ->
            NaptrLookupResult.failure(ENaptrLookupStatus.TRY_AGAIN, "timed out"));

        SMPDNSResolutionException failure = assertThrows(SMPDNSResolutionException.class,
            () -> provider.getSMPURIOfParticipant(PARTICIPANT, ZONE));

        assertEquals(EErrorCode.DNS_TECHNICAL_FAILURE, failure.getErrorCode());
    }

    @Test
    void anUnknownParticipantIsAnAnswerAndIsNeverRetriedOverUdp() {
        List<ELookupNetworkMode> modes = new ArrayList<>();
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) -> {
            modes.add(mode);
            return NaptrLookupResult.failure(ENaptrLookupStatus.HOST_NOT_FOUND, "NXDOMAIN");
        });

        SMPDNSResolutionException failure = assertThrows(SMPDNSResolutionException.class,
            () -> provider.getSMPURIOfParticipant(PARTICIPANT, ZONE));

        assertEquals(EErrorCode.PARTICIPANT_NOT_REGISTERED, failure.getErrorCode());
        assertEquals(true, failure.getErrorCode().isParticipantUnknown());
        assertEquals(List.of(ELookupNetworkMode.TCP), modes);
    }

    @Test
    void everyCallQueriesTheNetworkAgain() throws Exception {
        List<ELookupNetworkMode> modes = new ArrayList<>();
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) -> {
            modes.add(mode);
            return smpAnswer(name, "https://smp.example.org");
        });

        provider.getSMPURIOfParticipant(PARTICIPANT, ZONE);
        provider.getSMPURIOfParticipant(PARTICIPANT, ZONE);

        assertEquals(2, modes.size());
    }

    @Test
    void anAnswerWithoutTheSmpServiceIsNotAMatchingSmp() {
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) ->
            NaptrLookupResult.success(new CommonsArrayList<>(
                record(name, "Other:Service", "https://other.example.org"))));

        SMPDNSResolutionException failure = assertThrows(SMPDNSResolutionException.class,
            () -> provider.getSMPURIOfParticipant(PARTICIPANT, ZONE));

        assertEquals(EErrorCode.NO_MATCHING_SMP_SERVICE, failure.getErrorCode());
    }

    @Test
    void buildsTheSameDnsNameAsTheLibraryProvider() {
        TcpFirstNaptrUrlProvider provider = new TcpFirstNaptrUrlProvider((name, mode) -> {
            throw new AssertionError("not queried");
        });

        String name = provider.getDNSNameOfParticipant(PARTICIPANT, ZONE);

        assertEquals(
            com.helger.smpclient.url.dns.PeppolNaptrURLProvider.MUTABLE_INSTANCE.getDNSNameOfParticipant(PARTICIPANT, ZONE),
            name);
    }

    private static NaptrLookupResult smpAnswer(Name name, String url) {
        return NaptrLookupResult.success(new CommonsArrayList<>(record(name, "Meta:SMP", url)));
    }

    private static NAPTRRecord record(Name name, String service, String url) {
        try {
            return new NAPTRRecord(Name.fromString(name.toString(), Name.root), DClass.IN, 60, 100, 10, "U",
                service, "!^.*$!" + url + "!", Name.root);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
