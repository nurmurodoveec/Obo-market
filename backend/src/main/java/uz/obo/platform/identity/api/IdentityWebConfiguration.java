package uz.obo.platform.identity.api;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import uz.obo.platform.identity.application.AuthenticatedSession;

/**
 * Applies {@link SessionInterceptor} to the API and lets controllers take the session as a
 * parameter.
 */
@Configuration
class IdentityWebConfiguration implements WebMvcConfigurer {

  private final SessionInterceptor interceptor;

  IdentityWebConfiguration(SessionInterceptor interceptor) {
    this.interceptor = interceptor;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(interceptor).addPathPatterns("/api/**");
  }

  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(
        new HandlerMethodArgumentResolver() {
          @Override
          public boolean supportsParameter(MethodParameter parameter) {
            return parameter.getParameterType() == AuthenticatedSession.class;
          }

          @Override
          public Object resolveArgument(
              MethodParameter parameter,
              ModelAndViewContainer container,
              NativeWebRequest request,
              WebDataBinderFactory binderFactory) {
            Object session =
                request.getAttribute(
                    SessionInterceptor.SESSION_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
            if (session == null) {
              throw new IllegalStateException(
                  "A method taking AuthenticatedSession must be marked @RequireSession");
            }
            return session;
          }
        });
  }
}
