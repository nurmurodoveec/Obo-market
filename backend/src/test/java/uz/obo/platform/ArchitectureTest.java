package uz.obo.platform;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The structure rules of docs/ARCHITECTURE.md, checked on every build. */
class ArchitectureTest {

  private static final String BASE_PACKAGE = "uz.obo.platform";
  private static final String ROOT = BASE_PACKAGE + ".";
  private static final JavaClasses PRODUCTION_CODE =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages(BASE_PACKAGE);
  private static final String[] FRAMEWORKS = {
    "org.springframework..",
    "jakarta..",
    "org.hibernate..",
    "tools.jackson..",
    "com.fasterxml.jackson.."
  };

  @Test
  void domainIsPlainJava() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage(ROOT + "*.domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(FRAMEWORKS);

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void domainKnowsNoOtherLayer() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage(ROOT + "*.domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                ROOT + "*.api..",
                ROOT + "*.application..",
                ROOT + "*.infrastructure..",
                ROOT + "common.web..");

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void applicationKnowsNeitherWebNorPersistence() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage(ROOT + "*.application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                ROOT + "*.api..", ROOT + "*.infrastructure..", ROOT + "common.web..", "jakarta..");

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void apiAndInfrastructureDoNotKnowEachOther() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage(ROOT + "*.api..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage(ROOT + "*.infrastructure..")
            .andShould()
            .dependOnClassesThat()
            .resideInAPackage("jakarta.persistence..");

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void infrastructureDoesNotKnowTheApi() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage(ROOT + "*.infrastructure..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(ROOT + "*.api..", ROOT + "common.web..");

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void sharedKernelIsPlainJava() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAnyPackage(
                ROOT + "common.error..",
                ROOT + "common.money..",
                ROOT + "common.page..",
                ROOT + "common.pack..",
                ROOT + "common.contact..",
                ROOT + "common.security..",
                ROOT + "common.text..",
                ROOT + "common.upload..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(FRAMEWORKS);

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void commonDependsOnNoModule() {
    ArchRule rule =
        classes().that().resideInAPackage(ROOT + "common..").should(dependOnNoBusinessModule());

    rule.check(PRODUCTION_CODE);
  }

  @Test
  void modulesMeetOnlyThroughTheApplicationLayer() {
    ArchRule rule =
        classes()
            .that()
            .resideInAPackage(BASE_PACKAGE + "..")
            .should(useOtherModulesOnlyThroughTheirApplicationLayer());

    rule.check(PRODUCTION_CODE);
  }

  /** {@code catalog} for {@code uz.obo.platform.catalog.domain.Product}; empty outside modules. */
  private static Optional<String> businessModule(JavaClass type) {
    String name = type.getPackageName();
    if (!name.startsWith(ROOT)) {
      return Optional.empty();
    }
    String module = name.substring(ROOT.length()).split("\\.")[0];
    return module.equals("common") ? Optional.empty() : Optional.of(module);
  }

  private static ArchCondition<JavaClass> dependOnNoBusinessModule() {
    return new ArchCondition<>("depend on no business module") {
      @Override
      public void check(JavaClass type, ConditionEvents events) {
        for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
          if (businessModule(dependency.getTargetClass()).isPresent()) {
            events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
          }
        }
      }
    };
  }

  private static ArchCondition<JavaClass> useOtherModulesOnlyThroughTheirApplicationLayer() {
    return new ArchCondition<>("use other modules only through their application layer") {
      @Override
      public void check(JavaClass type, ConditionEvents events) {
        Optional<String> own = businessModule(type);
        for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
          JavaClass target = dependency.getTargetClass();
          Optional<String> other = businessModule(target);
          boolean crossesModules = own.isPresent() && other.isPresent() && !own.equals(other);
          boolean throughApplication =
              target.getPackageName().startsWith(ROOT + other.orElse("") + ".application");
          if (crossesModules && !throughApplication) {
            events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
          }
        }
      }
    };
  }
}
