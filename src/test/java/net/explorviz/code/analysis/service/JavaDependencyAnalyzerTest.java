package net.explorviz.code.analysis.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.explorviz.code.analysis.handler.JavaFileDataHandler;
import net.explorviz.code.analysis.parser.UntimedParserServices;
import net.explorviz.code.proto.ClassData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.FunctionData;
import org.junit.jupiter.api.Test;

class JavaDependencyAnalyzerTest {

  private static final String SOURCE =
      """
      package net.example.shop;

      import java.util.List;
      import net.example.repo.OrderRepository;

      public class OrderService extends BaseService implements Service {
        private static final Logger LOGGER = LoggerFactory.getLogger(OrderService.class);
        private final OrderRepository repository;

        public OrderService(OrderRepository repository) {
          super(new Clock());
          this.repository = repository;
        }

        public void place(Order order, PaymentGateway gateway) {
          LOGGER.info("placing");
          Validator.check(order);
          repository.save(order);
          this.repository.flush();
          var invoice = new Invoice(order);
          invoice.send();
          gateway.charge(order.total());
          List<Order> orders = List.of(order);
          orders.forEach(Notifier::notify);
          java.util.Objects.requireNonNull(order);
          helper();
          super.audit();
        }

        public void place(Order order) {
          OrderService.helper();
        }

        private static void helper() {}

        int depth(int level) {
          return level == 0 ? 0 : depth(level - 1);
        }

        static class Item {
          void price(Money money) {
            money.convert();
            helper();
          }
        }
      }
      """;

  @Test
  void addsCalledMethodsToMethods() {
    final Map<String, List<String>> calls = callsByMethod(parse(true).getClasses(0));

    assertEquals(List.of("Clock#Clock/0", "BaseService#BaseService/1"), calls.get("OrderService"));
    assertEquals(
        List.of(
            "Invoice#Invoice/1",
            "Logger#info/1",
            "Validator#check/1",
            "OrderRepository#save/1",
            "OrderRepository#flush/0",
            "Invoice#send/0",
            "PaymentGateway#charge/1",
            "Order#total/0",
            "List#of/1",
            "List#forEach/1",
            "Objects#requireNonNull/1",
            "OrderService#helper/0",
            "BaseService#audit/0",
            "Notifier#notify"),
        calls.get("place/1"));
    // Calls of methods of the class itself are dependencies between its methods.
    assertEquals(List.of("OrderService#helper/0"), calls.get("place/2"));
    assertEquals(List.of(), calls.get("helper"));
    // A recursive call is a call of the method itself.
    assertEquals(List.of("OrderService#depth/1"), calls.get("depth"));
    assertEquals(
        List.of("Money#convert/0", "OrderService#helper/0"),
        callsByMethod(parse(true).getClasses(0).getInnerClasses(0)).get("price"));
  }

  @Test
  void keepsTheStructureOfTheAntlrParser() {
    final FileData withDependencies = withoutOutgoingCalls(parse(true));
    assertEquals(withoutOutgoingCalls(parse(false)), withDependencies);
  }

  private static FileData parse(final boolean analyzeDependencies) {
    final JavaFileDataHandler handler =
        UntimedParserServices.java().parseFileContent(SOURCE, "OrderService.java", "hash");
    if (analyzeDependencies) {
      JavaDependencyAnalyzer.analyze(handler, SOURCE);
    }
    return handler.getProtoBufObject();
  }

  /** Overloads are keyed by their order of declaration: place/1, place/2. */
  private static Map<String, List<String>> callsByMethod(final ClassData classData) {
    final Map<String, Integer> seen = new java.util.HashMap<>();
    return classData.getFunctionsList().stream()
        .collect(
            Collectors.toMap(
                f -> {
                  final long overloads =
                      classData.getFunctionsList().stream()
                          .filter(g -> g.getName().equals(f.getName()))
                          .count();
                  return overloads > 1
                      ? f.getName() + "/" + seen.merge(f.getName(), 1, Integer::sum)
                      : f.getName();
                },
                FunctionData::getOutgoingMethodCallsList));
  }

  private static FileData withoutOutgoingCalls(final FileData fileData) {
    final FileData.Builder builder = fileData.toBuilder();
    builder.getClassesBuilderList().forEach(JavaDependencyAnalyzerTest::clearCalls);
    return builder.build();
  }

  private static void clearCalls(final ClassData.Builder classData) {
    classData.getFunctionsBuilderList().forEach(FunctionData.Builder::clearOutgoingMethodCalls);
    classData.getInnerClassesBuilderList().forEach(JavaDependencyAnalyzerTest::clearCalls);
  }
}
