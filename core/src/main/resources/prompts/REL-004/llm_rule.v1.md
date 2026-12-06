Режим оценки качества «только LLM»: статический анализатор не запускался. Найди в компоненте React или Angular
все таймеры, слушатели и подписки на долгоживущие источники, которые не отменяются при уничтожении компонента:
setInterval, addEventListener, WebSocket, EventSource, Observer, subscribe на interval, timer, fromEvent,
Subject, store, valueChanges, router.events.

Не считай нарушением: очистку в функции, которую возвращает useEffect; takeUntil, takeUntilDestroyed, take(1),
first(), async-пайп; отписку в ngOnDestroy, в том числе в базовом классе; HTTP-запросы, которые завершаются сами.

findings: по одному элементу на нарушение; evidence — строка кода, где запускается таймер, слушатель или
подписка, дословно. Если нарушений нет, верни пустой findings.
