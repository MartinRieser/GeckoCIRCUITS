package gecko.rest.controller;

import gecko.rest.service.LocalFileDialogService;
import gecko.rest.service.LocalFileDialogService.OpenFileResult;
import gecko.rest.service.LocalFileDialogService.SaveFileResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LocalFileDialogControllerTest {

    private LocalFileDialogService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(LocalFileDialogService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new LocalFileDialogController(service)).build();
    }

    @Test
    void capabilitiesAllowsIpv4AndIpv6Loopback() throws Exception {
        when(service.isAvailable()).thenReturn(true);

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("::1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("0:0:0:0:0:0:0:1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("::ffff:127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void allowsMatchingLoopbackHostAndOriginIncludingViteProxyAndDefaultPorts() throws Exception {
        when(service.isAvailable()).thenReturn(true);

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:8080")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .header("Host", "localhost:5173")
                        .header("Origin", "http://localhost:5173")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .header("Host", "localhost")
                        .header("Origin", "http://localhost:80")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(80);
                            return req;
                        }))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .header("Host", "[0:0:0:0:0:0:0:1]:8080")
                        .header("Origin", "http://[0:0:0:0:0:0:0:1]:8080")
                        .with(req -> {
                            req.setRemoteAddr("0:0:0:0:0:0:0:1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsNonLoopbackAndForwardedRequests() throws Exception {
        when(service.isAvailable()).thenReturn(true);

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.42");
                            return req;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(header().string(LocalFileDialogController.LOCAL_FS_GUARD_HEADER, "rejected"));

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("localhost");
                            return req;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(header().string(LocalFileDialogController.LOCAL_FS_GUARD_HEADER, "rejected"));

        for (String header : new String[]{"X-Forwarded-For", "Forwarded", "X-Real-IP", "X-Forwarded-Host"}) {
            mockMvc.perform(get("/api/v1/local-fs/capabilities")
                            .header(header, "10.0.0.5")
                            .with(req -> {
                                req.setRemoteAddr("127.0.0.1");
                                return req;
                            }))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string(LocalFileDialogController.LOCAL_FS_GUARD_HEADER, "rejected"));

            mockMvc.perform(post("/api/v1/local-fs/open-circuit")
                            .header(header, "10.0.0.5")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}")
                            .with(req -> {
                                req.setRemoteAddr("127.0.0.1");
                                return req;
                            }))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/v1/local-fs/save-circuit")
                            .header(header, "10.0.0.5")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"base64\":\"QUJD\"}")
                            .with(req -> {
                                req.setRemoteAddr("127.0.0.1");
                                return req;
                            }))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/v1/local-fs/save-file")
                            .header(header, "10.0.0.5")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"path\":\"C:\\\\a.ipes\",\"base64\":\"QUJD\"}")
                            .with(req -> {
                                req.setRemoteAddr("127.0.0.1");
                                return req;
                            }))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/v1/local-fs/read-ipes")
                            .header(header, "10.0.0.5")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"path\":\"C:\\\\a.ipes\"}")
                            .with(req -> {
                                req.setRemoteAddr("127.0.0.1");
                                return req;
                            }))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void rejectsNonLoopbackHostAndMismatchedOrigin() throws Exception {
        when(service.isAvailable()).thenReturn(true);

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .header("Host", "evil.example.com:8080")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/local-fs/save-file")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"C:\\\\a.ipes\",\"base64\":\"QUJD\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/local-fs/read-ipes")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://evil.example.com:8080")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"C:\\\\a.ipes\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/local-fs/open-circuit")
                        .header("Host", "localhost:8080")
                        .header("Origin", "https://localhost:8080")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setScheme("http");
                            req.setServerPort(8080);
                            return req;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(header().string(LocalFileDialogController.LOCAL_FS_GUARD_HEADER, "rejected"));
    }

    @Test
    void saveFileDirectPathForbiddenDoesNotSetLoopbackGuardHeader() throws Exception {
        when(service.isAvailable()).thenReturn(true);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "outside approved directory"))
                .when(service).saveFileDirect(any(), any());

        mockMvc.perform(post("/api/v1/local-fs/save-file")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"C:\\\\outside\\\\a.hpp\",\"base64\":\"QUJD\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(LocalFileDialogController.LOCAL_FS_GUARD_HEADER));
    }

    @Test
    void returns501WhenDialogsUnavailable() throws Exception {
        when(service.isAvailable()).thenReturn(false);

        mockMvc.perform(get("/api/v1/local-fs/capabilities")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));

        mockMvc.perform(post("/api/v1/local-fs/open-circuit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isNotImplemented());

        mockMvc.perform(post("/api/v1/local-fs/open-native-library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isNotImplemented());

        mockMvc.perform(post("/api/v1/local-fs/save-circuit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"base64\":\"QUJD\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isNotImplemented());

        mockMvc.perform(post("/api/v1/local-fs/save-file")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"C:\\\\a.ipes\",\"base64\":\"QUJD\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isNotImplemented());

        mockMvc.perform(post("/api/v1/local-fs/read-ipes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"C:\\\\a.ipes\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void proxiesOpenAndSaveOperationsOnLoopback() throws Exception {
        when(service.isAvailable()).thenReturn(true);
        when(service.openCircuit(any())).thenReturn(OpenFileResult.picked("a.ipes", "C:\\a.ipes", "QUJD"));
        when(service.saveCircuit(any(), any(), any())).thenReturn(SaveFileResult.saved("C:\\b.ipes"));

        mockMvc.perform(post("/api/v1/local-fs/open-circuit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPath\":\"C:\\\\prev.ipes\"}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("picked"))
                .andExpect(jsonPath("$.path").value("C:\\a.ipes"));

        mockMvc.perform(post("/api/v1/local-fs/save-circuit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"base64\":\"QUJD\",\"suggestedName\":\"b.ipes\",\"currentPath\":null}")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("saved"))
                .andExpect(jsonPath("$.path").value("C:\\b.ipes"));
    }
}
