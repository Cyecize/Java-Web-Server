package com.cyecize.summer.areas.routing;

import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.http.MultipartFile;
import com.cyecize.ioc.models.DependencyParam;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletRequestImpl;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.HttpSoletResponseImpl;
import com.cyecize.solet.SoletLogger;
import com.cyecize.summer.areas.routing.models.ActionInvokeResult;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.routing.models.UploadedFileImpl;
import com.cyecize.summer.areas.routing.services.ActionMethodResultHandlerImpl;
import com.cyecize.summer.areas.startup.resolvers.SoletLoggerDependencyResolver;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.validation.interfaces.DataAdapter;
import com.cyecize.summer.areas.validation.services.DataAdapterStorageService;
import com.cyecize.summer.areas.validation.services.ObjectBindingServiceImpl;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.common.models.JsonResponse;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.common.models.ModelAndView;
import com.cyecize.summer.constants.ContentTypes;
import com.cyecize.summer.constants.GeneralConstants;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SummerCoreBugFixesTest {

    // C10 subclass fixtures (previously failed inverted isAssignableFrom check!)
    static class CustomJsonResponse extends JsonResponse {
        CustomJsonResponse() {
            setStatusCode(HttpStatus.CREATED);
            addAttribute("custom", "ok");
        }
    }

    static class ProxiedModelAndView extends ModelAndView {
        ProxiedModelAndView(String view) {
            super(view);
        }
    }

    static class SampleDto {
        public static final String CONSTANT = "unchanged";
        public String name;
        public int count;
    }

    static class ExceptionListeners {
        @ExceptionListener(Exception.class) void onAny() {}
        @ExceptionListener(RuntimeException.class) void onRuntime() {}
        @ExceptionListener(IllegalArgumentException.class) void onIllegalArg() {}
        @ExceptionListener(IllegalStateException.class) void onIllegalState() {}
        @ExceptionListener(IOException.class) void onIo() {}
    }

    private static DependencyContainer stubContainer(Map<Class<?>, Object> beans) {
        return new DependencyContainer() {
            @Override public void addFlashService(Object s) {}
            @Override public void clearFlashServices() {}
            @Override public void reloadServices(ServiceLifeSpan l) {}
            @Override public void reload(ServiceDetails sd) {}
            @Override public void reload(Class<?> t) {}
            @Override public void update(Object s) {}
            @Override public void update(Class<?> t, Object i) {}
            @Override public void update(Class<?> t, Object i, boolean d) {}
            @SuppressWarnings("unchecked")
            @Override public <T> T getService(Class<T> t) { return (T) beans.get(t); }
            @SuppressWarnings("unchecked")
            @Override public <T> T getService(Class<?> t, String n) { return (T) beans.get(t); }
            @Override public <T> T getNewInstance(Class<?> t) { return null; }
            @Override public <T> T getNewInstance(Class<?> t, String n) { return null; }
            @Override public ServiceDetails getServiceDetails(Class<?> t) { return null; }
            @Override public ServiceDetails getServiceDetails(Class<?> t, String n) { return null; }
            @Override public <T> T getFlashService(Class<?> t) { return null; }
            @Override public Collection<Class<?>> getAllScannedClasses() { return List.of(); }
            @Override public Collection<ServiceDetails> getImplementations(Class<?> t) { return List.of(); }
            @Override public Collection<ServiceDetails> getServicesByAnnotation(Class<? extends Annotation> a) { return List.of(); }
            @Override public Collection<ServiceDetails> getAllServices() { return List.of(); }
            @Override public Collection<ServiceDetails> getServicesByLifeSpan(ServiceLifeSpan l) { return List.of(); }
        };
    }

    @Test
    void c10ResultHandlerDispatchesSubclassesProxiesExternalRedirectsAndJsonDtos() {
        HttpRequestImpl rawReq = new HttpRequestImpl();
        rawReq.setRequestURL("/test");
        HttpSoletRequestImpl req = new HttpSoletRequestImpl(rawReq);
        req.setContextPath("");

        HttpSoletResponseImpl res = new HttpSoletResponseImpl(new HttpResponseImpl(), new ByteArrayOutputStream());
        DependencyContainer container = stubContainer(Map.of(
                ObjectMapper.class, new ObjectMapper(),
                HttpSoletResponse.class, res,
                HttpSoletRequest.class, req,
                Model.class, new Model()
        ));

        ActionMethodResultHandlerImpl handler = new ActionMethodResultHandlerImpl(container, (view, m) -> "rendered:" + view);

        // 1. Subclass of JsonResponse must be handled as JsonResponse (setting 201 + application/json)
        handler.handleActionResult(new ActionInvokeResult(null, new CustomJsonResponse(), ContentTypes.TEXT_HTML));
        assertEquals(HttpStatus.CREATED, res.getStatusCode());
        assertEquals(ContentTypes.APPLICATION_JSON, res.getHeaders().get("Content-Type"));
        assertTrue(new String(res.getContent(), StandardCharsets.UTF_8).contains("\"custom\":\"ok\""));

        // 2. Subclass/proxy of ModelAndView must render via TemplateRenderingService
        HttpSoletResponseImpl res2 = new HttpSoletResponseImpl(new HttpResponseImpl(), new ByteArrayOutputStream());
        DependencyContainer c2 = stubContainer(Map.of(
                ObjectMapper.class, new ObjectMapper(),
                HttpSoletResponse.class, res2,
                HttpSoletRequest.class, req,
                Model.class, new Model()
        ));
        ActionMethodResultHandlerImpl h2 = new ActionMethodResultHandlerImpl(c2, (view, m) -> "rendered:" + view);
        h2.handleActionResult(new ActionInvokeResult(null, new ProxiedModelAndView("home.twig"), ContentTypes.TEXT_HTML));
        assertEquals("rendered:home.twig", new String(res2.getContent(), StandardCharsets.UTF_8));

        // 3. External redirect:https://example.com must NOT be broken by split(":") or prefixed with contextPath
        HttpSoletResponseImpl res3 = new HttpSoletResponseImpl(new HttpResponseImpl(), new ByteArrayOutputStream());
        DependencyContainer c3 = stubContainer(Map.of(
                ObjectMapper.class, new ObjectMapper(),
                HttpSoletResponse.class, res3,
                HttpSoletRequest.class, req,
                Model.class, new Model()
        ));
        ActionMethodResultHandlerImpl h3 = new ActionMethodResultHandlerImpl(c3, (view, m) -> view);
        h3.handleActionResult(new ActionInvokeResult(null, new ModelAndView("redirect:https://example.com/ok"), ContentTypes.TEXT_HTML));
        assertEquals("https://example.com/ok", res3.getHeaders().get("Location"));

        // 4. Plain POJO return sets Content-Type: application/json instead of text/html
        HttpSoletResponseImpl res4 = new HttpSoletResponseImpl(new HttpResponseImpl(), new ByteArrayOutputStream());
        DependencyContainer c4 = stubContainer(Map.of(
                ObjectMapper.class, new ObjectMapper(),
                HttpSoletResponse.class, res4,
                HttpSoletRequest.class, req,
                Model.class, new Model()
        ));
        ActionMethodResultHandlerImpl h4 = new ActionMethodResultHandlerImpl(c4, (view, m) -> view);
        h4.handleActionResult(new ActionInvokeResult(null, Map.of("hello", "world"), ContentTypes.TEXT_HTML));
        assertEquals(ContentTypes.APPLICATION_JSON, res4.getHeaders().get("Content-Type"));
    }

    @Test
    void c11JsonBindingWorksWithCharsetParameterAndSkipsStaticFinalFields() {
        HttpRequestImpl rawReq = new HttpRequestImpl();
        rawReq.addHeader("Content-Type", "application/json; charset=UTF-8");
        rawReq.addBodyParameter(GeneralConstants.HTTP_REQUEST_RAW_BODY_PAYLOAD_PARAM, "{\"name\":\"bove\",\"count\":7}");
        HttpSoletRequestImpl req = new HttpSoletRequestImpl(rawReq);

        DependencyContainer container = stubContainer(Map.of(
                ObjectMapper.class, new ObjectMapper(),
                HttpSoletRequest.class, req
        ));
        ObjectBindingServiceImpl binder = new ObjectBindingServiceImpl(container, new DataAdapterStorageService() {
            @Override public boolean hasDataAdapter(String t) { return false; }
            @Override public <T extends DataAdapter<?>> DataAdapter<?> getDataAdapter(Class<T> c) { return null; }
            @Override public <T extends DataAdapter<?>> DataAdapter<?> getDataAdapter(String t, Class<T> c) { return null; }
            @Override public DataAdapter<?> getDataAdapter(String t) { return null; }
        });

        SampleDto dto = new SampleDto();
        binder.populateBindingModel(dto);
        assertEquals("bove", dto.name);
        assertEquals(7, dto.count);
        assertEquals("unchanged", SampleDto.CONSTANT);
    }

    @Test
    void h10ActionMethodCompareToObeysTimSortContract() throws Exception {
        Method[] methods = ExceptionListeners.class.getDeclaredMethods();
        List<ActionMethod> list = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            for (Method m : methods) {
                list.add(new ActionMethod("", "", m, ContentTypes.TEXT_HTML, null));
            }
        }
        assertDoesNotThrow(() -> Collections.sort(list));
        Class<?> last = list.get(list.size() - 1).getMethod().getAnnotation(ExceptionListener.class).value();
        assertEquals(Exception.class, last);
    }

    @Test
    void soletLoggerResolverOnlyMatchesSoletLoggerNotObject() {
        SoletLoggerDependencyResolver resolver = new SoletLoggerDependencyResolver(null);
        assertTrue(resolver.canResolve(new DependencyParam(SoletLogger.class, null, new Annotation[0])));
        assertFalse(resolver.canResolve(new DependencyParam(Object.class, null, new Annotation[0])));
    }

    @Test
    void uploadedFileReturnsFullFilePathHandlesExtensionlessAndBlocksTraversal(@TempDir Path assetsDir) throws Exception {
        MultipartFile mf = new MultipartFile() {
            @Override public long getFileLength() { return 4L; }
            @Override public String getContentType() { return "text/plain"; }
            @Override public String getFileName() { return "README"; }
            @Override public String getFieldName() { return "doc"; }
            @Override public InputStream getInputStream() { return new ByteArrayInputStream("data".getBytes(StandardCharsets.UTF_8)); }
            @Override public byte[] getBytes() { return "data".getBytes(StandardCharsets.UTF_8); }
        };

        UploadedFileImpl uf = new UploadedFileImpl(assetsDir.toString(), mf);
        String saved = uf.save("uploads");
        assertTrue(Files.isRegularFile(Path.of(saved)), "save() must return saved file path, not directory");
        assertEquals("data", Files.readString(Path.of(saved)));

        assertThrows(IOException.class, () -> uf.save("../../outside", "evil.txt", true));
    }
}
