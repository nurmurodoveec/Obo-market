package uz.obo.platform.common.web;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

/**
 * Request bodies must use the documented JSON types. Together with the {@code spring.jackson}
 * settings in application.yml this refuses unknown fields, {@code "1"} for a number and, here, a
 * number or boolean where text is expected.
 */
@Configuration
class StrictJsonConfiguration {

  @Bean
  JsonMapperBuilderCustomizer textIsNeverReadFromOtherJsonTypes() {
    return builder ->
        builder.withCoercionConfig(
            LogicalType.Textual,
            text ->
                text.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail));
  }
}
