package localfieldtime.gametest.support;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import localfieldtime.LocalFieldTime;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.gamerules.GameRuleMap;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.loading.ServerModLoader;
import net.neoforged.neoforgespi.language.ModFileScanData;

/**
 * Registers every {@link GameTest} method of every {@link GameTestHolder} class: its function in the test-function
 * registry, one environment per batch name, and a test instance with id {@code <namespace>:<class>.<method>} in lower
 * case. Checks the number of tests per namespace and the shape of every test method, and on the game-test server
 * fails start-up when either is wrong, so a test cannot silently drop out of the run.
 */
@EventBusSubscriber(modid = LocalFieldTime.MODID)
public final class GameTestRegistrar {
    /** Tests per namespace. */
    private static final Map<String, Integer> EXPECTED = Map.of(
            "localfieldtime", 207, "localfieldtime_irons", 1, "localfieldtime_perf", 1);

    private record Entry(Identifier id, String namespace, GameTest spec, Method method) {
    }

    private static List<Entry> entries;

    private GameTestRegistrar() {
    }

    /** Registers one distinct function object per test method. */
    @SubscribeEvent
    static void registerFunctions(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, helper -> {
            for (Entry e : entries()) {
                helper.register(e.id(), invoker(e.method()));
            }
        });
    }

    /** Registers the batch environments and the test instances; runs on every registry load. */
    @SubscribeEvent
    static void registerTests(RegisterGameTestsEvent event) {
        Map<Identifier, Holder<TestEnvironmentDefinition<?>>> batches = new HashMap<>();
        for (Entry e : entries()) {
            String batch = e.spec().batch().isEmpty() ? e.id().getPath() : e.spec().batch();
            Identifier batchId = Identifier.fromNamespaceAndPath(e.namespace(), "batch/" + batch);
            Holder<TestEnvironmentDefinition<?>> environment =
                    batches.computeIfAbsent(batchId, id -> event.registerEnvironment(id, baseline()));
            TestData<Holder<TestEnvironmentDefinition<?>>> data = new TestData<>(environment,
                    Identifier.fromNamespaceAndPath(e.namespace(), e.spec().template()),
                    e.spec().timeoutTicks(), e.spec().setupTicks(), e.spec().required());
            event.registerTest(e.id(),
                    new FunctionGameTestInstance(ResourceKey.create(Registries.TEST_FUNCTION, e.id()), data));
        }
    }

    /**
     * The game rules every batch runs with: no random ticks and no fire spread, as on the test server the tests were
     * written for; mob spawning and weather are already off on the game-test server.
     */
    private static TestEnvironmentDefinition<?> baseline() {
        GameRuleMap rules = GameRuleMap.of();
        rules.set(GameRules.RANDOM_TICK_SPEED, 0);
        rules.set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        return new TestEnvironmentDefinition.SetGameRules(rules);
    }

    private static synchronized List<Entry> entries() {
        if (entries == null) {
            entries = scan();
        }
        return entries;
    }

    /** Finds and checks every test; reports all problems at once. */
    private static List<Entry> scan() {
        List<Entry> found = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (Class<?> c : holderClasses(problems)) {
            String namespace = c.getAnnotation(GameTestHolder.class).value();
            PrefixGameTestTemplate prefix = c.getAnnotation(PrefixGameTestTemplate.class);
            if (prefix == null || prefix.value()) {
                problems.add(c.getSimpleName() + ": needs @PrefixGameTestTemplate(false)");
            }
            Method[] methods = c.getDeclaredMethods();
            Arrays.sort(methods, Comparator.comparing(Method::getName));
            for (Method m : methods) {
                int mod = m.getModifiers();
                boolean shaped = Modifier.isStatic(mod) && m.getReturnType() == void.class
                        && Arrays.equals(m.getParameterTypes(), new Class<?>[] {GameTestHelper.class});
                GameTest spec = m.getAnnotation(GameTest.class);
                String name = c.getSimpleName() + "." + m.getName();
                if (spec == null) {
                    if (shaped && Modifier.isPublic(mod)) {
                        problems.add(name + ": a public static test-shaped method without @GameTest");
                    }
                    continue;
                }
                if (!shaped || !Modifier.isPublic(mod)) {
                    problems.add(name + ": @GameTest needs a public static void method taking a GameTestHelper");
                    continue;
                }
                Identifier id = Identifier.fromNamespaceAndPath(namespace,
                        c.getSimpleName().toLowerCase(Locale.ROOT) + "." + m.getName().toLowerCase(Locale.ROOT));
                found.add(new Entry(id, namespace, spec, m));
            }
        }
        checkIdsAndCounts(found, problems);
        if (!problems.isEmpty()) {
            String report = "GameTest registration: " + String.join("; ", problems);
            if (ServerModLoader.isGameTestServer()) {
                throw new IllegalStateException(report);
            }
            LocalFieldTime.LOGGER.error(report);
        }
        Map<String, Integer> counts = new TreeMap<>();
        found.forEach(e -> counts.merge(e.namespace(), 1, Integer::sum));
        LocalFieldTime.LOGGER.info("GameTests registered per namespace: {}", counts);
        return List.copyOf(found);
    }

    private static void checkIdsAndCounts(List<Entry> found, List<String> problems) {
        Set<Identifier> ids = new HashSet<>();
        Map<String, Integer> counts = new TreeMap<>();
        for (Entry e : found) {
            if (!ids.add(e.id())) {
                problems.add("duplicate test id " + e.id());
            }
            counts.merge(e.namespace(), 1, Integer::sum);
        }
        Set<String> namespaces = new HashSet<>(EXPECTED.keySet());
        namespaces.addAll(counts.keySet());
        for (String ns : namespaces) {
            int expected = EXPECTED.getOrDefault(ns, 0);
            int actual = counts.getOrDefault(ns, 0);
            if (expected != actual) {
                problems.add("namespace " + ns + " has " + actual + " tests, expected " + expected);
            }
        }
    }

    /** The holder classes in this mod's scan data, sorted by name. */
    private static List<Class<?>> holderClasses(List<String> problems) {
        String holder = GameTestHolder.class.getName();
        List<String> names = ModList.get().getAllScanData().stream()
                .map(ModFileScanData::getAnnotations)
                .flatMap(Set::stream)
                .filter(a -> holder.equals(a.annotationType().getClassName()))
                .map(a -> a.clazz().getClassName())
                .distinct()
                .sorted()
                .toList();
        List<Class<?>> classes = new ArrayList<>();
        for (String name : names) {
            try {
                classes.add(Class.forName(name, true, GameTestRegistrar.class.getClassLoader()));
            } catch (ClassNotFoundException e) {
                problems.add("cannot load holder class " + name + ": " + e);
            }
        }
        return classes;
    }

    /** Calls the test method; an exception that is not a RuntimeException, an Error included, becomes one. */
    private static Consumer<GameTestHelper> invoker(Method method) {
        return helper -> {
            try {
                method.invoke(null, helper);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof RuntimeException re) {
                    throw re;
                }
                throw new RuntimeException(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        };
    }
}
