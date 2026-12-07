package ru.ssau.autoreview.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TypeScriptComplexityTests {

    @Test
    void countsNestedBranchesAndIgnoresTypesAndLiteralText() {
        ComplexitySource source = new ComplexitySource("""
                export async function* build<Row>(input?: Row) {
                    type Choice<T> = T extends string ? 1 : 0;
                    const message = `if || && ? : ${input?.length ?? 0}`;
                    const pattern = /if|while|[?:&&]/;
                    const nested = (value?: number) => value ? 1 : 0;
                    const object = { run() { if (input) return nested(); } };
                    for await (const row of source) {
                        let ready = row && input || row?.ready;
                        ready &&= row.a;
                        ready ||= row.b;
                        ready ??= row.c;
                        do update(); while (ready);
                        while (ready) update();
                    }
                    try { yield message; } catch { yield ''; }
                    // if while || ?
                }
                """);

        assertThat(TypeScriptComplexity.analyze(source, false)).singleElement().satisfies(unit -> {
            assertThat(unit.name()).isEqualTo("build");
            assertThat(unit.branches()).isEqualTo(Map.of(
                    "if", 1, "for", 1, "while", 1, "do-while", 1, "catch", 1, "?:", 1, "&& и ||", 4, "??", 2));
        });
    }

    @Test
    void discoversClassMembersObjectFunctionsAndTopLevelCallbacks() {
        ComplexitySource source = new ComplexitySource("""
                @Component({ selector: "app-orders" })
                class Orders {
                    constructor() { if (x) start(); }
                    // reviewer-ignore: MNT-001 framework callback
                    @Method()
                    async ngOnInit() { rows.subscribe(row => { if (row) open(row); }); }
                    get visible() { return flag ? 1 : 0; }
                    set visible(flag: boolean) { if (flag) show(); }
                    #onSave = () => state ?? fallback;
                }
                export const api = {
                    load() { if (x) return 1; },
                    save: function () { if (x) return 2; },
                };
                app.post("/orders",
                    async (req, res) => { if (req.body) send(res); }
                );
                const server = createServer(() => { if (offline) stop(); });
                """);

        List<ComplexityUnit> units = TypeScriptComplexity.analyze(source, false);

        assertThat(units).extracting(ComplexityUnit::name).containsExactly(
                "constructor", "ngOnInit", "visible", "visible", "#onSave", "api.load", "api.save",
                "app.post(\"/orders\")", "<анонимная функция>");
        ComplexityUnit method = units.get(1);
        assertThat(source.line(method.declarationStart())).isEqualTo(5);
        assertThat(source.line(method.nameStart())).isEqualTo(6);
        assertThat(source.suppressed(method)).isTrue();
        assertThat(method.branches()).containsExactlyEntriesOf(Map.of("if", 1));
        ComplexityUnit handler = units.get(7);
        assertThat(source.line(handler.nameStart())).isEqualTo(16);
        assertThat(source.line(handler.end() - 1)).isEqualTo(16);
    }

    @Test
    void identifiesReactComponentsThroughWrappersAndCountsOnlyJsxExpressions() {
        ComplexitySource source = new ComplexitySource("""
                const OrderCard = React.memo(forwardRef((props: Props) => (
                    <section title={props?.title || 'order'}>
                        if while &amp;&amp; ? :
                        {props.ready && <Button />}
                        {props.order ? <Order /> : null}
                    </section>
                )));
                function useCard() { return <OrderCard />; }
                function Calculate() { return left < right ? 1 : 0; }
                function Cached() { const markup = <OrderCard />; return markup; }
                class Overlay { render() { return <OrderCard />; } }
                """);

        List<ComplexityUnit> units = TypeScriptComplexity.analyze(source, true);

        assertThat(units).extracting(ComplexityUnit::reactComponent).containsExactly(true, false, false, false, false);
        assertThat(units.get(0).branches()).isEqualTo(Map.of("&& и ||", 2, "?:", 1));
        assertThat(source.line(units.get(0).end() - 1)).isEqualTo(7);
    }

    @Test
    void calculatesElevenForExpressHandlerNestedFunctionAndAngularMethod() {
        ComplexitySource source = new ComplexitySource("""
                router.post('/items', async (request, response) => {
                    const payload = request.body ?? {};
                    if (!payload.items || payload.items.length === 0) return response.sendStatus(400);
                    const id = request.user?.id ?? null;
                    for (const item of payload.items) {
                        if (!item.id || !item.count) return response.sendStatus(422);
                        collect(item, item.free ? 0 : item.price);
                    }
                    try { await commit(id); } catch (error) {
                        return response.sendStatus(error.retry ? 429 : 500);
                    }
                });
                function summarize(records: Record[], options?: Options) {
                    const format = (value: number) => options?.short ? shorten(value) : value;
                    function group(record: Record) {
                        if (record.size > 100) return 'large';
                        if (record.size > 10) return 'medium';
                        return record.size > 0 ? 'small' : 'empty';
                    }
                    for (const record of records) save(group(record), record.id ?? 0);
                    if (options?.ready && records.length > 0) publish(records.map(format));
                    while (queue.length > 1 || queue[0]?.expired) queue.shift();
                }
                @Component({ templateUrl: './orders.html' })
                class Orders {
                    ngOnInit() {
                        this.route.subscribe(route => {
                            const page = route.page ?? 1;
                            if (page < 1 || isNaN(page)) reset();
                            select(route.ready ? 'ready' : 'all');
                        });
                        this.user.subscribe(user => {
                            const canEdit = user && (user.admin || user.editor);
                            if (canEdit && dirty()) refresh();
                        });
                        if (!prod && debug) log();
                    }
                }
                """);

        List<ComplexityUnit> units = TypeScriptComplexity.analyze(source, false);

        assertThat(units).extracting(ComplexityUnit::name)
                .containsExactly("router.post('/items')", "summarize", "ngOnInit");
        assertThat(units).extracting(TypeScriptComplexityTests::complexity).containsExactly(11, 11, 11);
    }

    @Test
    void calculatesReactBoundaryComplexitiesAndKeepsTheOrdinaryThresholdForHooks() {
        String component = """
                export function OrderCard({ order, user }: Props) {
                    if (!order) return null;
                    const active = order.ready && user?.id === order.owner;
                    const cost = order.discount ? order.net : order.gross;
                    return (
                        <section title={order.urgent ? 'urgent' : 'regular'}>
                            <h3>{order.title || 'unknown'}</h3>
                            {order.lines.length && <Orders />}
                            {order.comment && <p>{order.comment}</p>}
                            {order.delivery ? <Delivery /> : <Pickup />}
                            {user && user.editor && <Editor />}
                            {active && cost > 0 && <Button />}
                            {order.tags?.length ? <Tags /> : null}
                            <footer>{order.date ?? order.created}</footer>
                        </section>
                    );
                }
                """;
        String hook = """
                function useCart(items: Item[], promo?: Promo) {
                    useEffect(() => {
                        let total = 0;
                        for (const item of items) {
                            if (!item.count || item.deleted) continue;
                            total += item.price ?? item.base;
                        }
                        if (promo && total >= promo.minimum) total -= promo.flat ? promo.amount : 0;
                        update(total > 0 ? total : 0);
                    }, [items, promo]);
                    const empty = !items.length || items[0].invalid;
                    return empty ? 'empty' : 'ready';
                }
                """;
        String nextComponent = component.replace("OrderCard", "OrderPreview")
                .replace("if (!order)", "if (!order || order.removed)");
        ComplexitySource source = new ComplexitySource(component + nextComponent + hook);

        List<ComplexityUnit> units = TypeScriptComplexity.analyze(source, true);

        assertThat(units).extracting(TypeScriptComplexityTests::complexity).containsExactly(15, 16, 11);
        assertThat(units).extracting(ComplexityUnit::reactComponent).containsExactly(true, true, false);
    }

    @Test
    void recognizesConstantSwitchBodiesAndRejectsExtraLogic() {
        ComplexitySource source = new ComplexitySource("""
                const missing = -1;
                enum option { Positive = 1 }
                let CURRENT = 3;
                function lookup(code: number) {
                    switch (code) {
                        case 1:
                        case 2: { return option.Positive; }
                        case 3: return missing;
                        case 4: return -1;
                        default: throw new Error('missing');
                    }
                }
                function extraLogic(code: number) {
                    switch (code) {
                        case 1: return lookup(code);
                        default: return null;
                    }
                }
                function extraStatement(code: number) {
                    log(code);
                    switch (code) {
                        case 1: return 1;
                        default: return 0;
                    }
                }
                function returnsParameter(code: number, DEFAULT: number) {
                    switch (code) {
                        case 1: return DEFAULT;
                        default: return 0;
                    }
                }
                function returnsMutableBinding(code: number) {
                    switch (code) {
                        case 1: return CURRENT;
                        default: return 0;
                    }
                }
                """);

        List<ComplexityUnit> units = TypeScriptComplexity.analyze(source, false);

        assertThat(units).extracting(ComplexityUnit::lookupSwitch).containsExactly(true, false, false, false, false);
        assertThat(units.get(0).branches()).containsExactlyEntriesOf(Map.of("case", 4));
    }

    private static int complexity(ComplexityUnit unit) {
        return 1 + unit.branches().values().stream().mapToInt(Integer::intValue).sum();
    }
}
