alter table rules
    drop constraint rules_category_check,
    drop constraint ck_rules_id,
    drop constraint ck_rules_category_prefix,
    add constraint rules_category_check
        check (category in ('Security','Reliability','Performance','Maintainability','Accessibility')),
    add constraint ck_rules_id check (id ~ '^(SEC|REL|PERF|MNT|A11Y)-[0-9]{3}$'),
    add constraint ck_rules_category_prefix check (
        split_part(id, '-', 1) = case category
            when 'Security' then 'SEC'
            when 'Reliability' then 'REL'
            when 'Performance' then 'PERF'
            when 'Maintainability' then 'MNT'
            when 'Accessibility' then 'A11Y'
        end
    );

insert into rules (id, title, category, platforms, default_severity, stage, enabled_by_default, docs, check_type, spec_version)
select id, title, 'Accessibility', array['react']::text[], severity, 1, true,
    jsonb_build_object('what', description, 'why', rationale, 'when', conditions, 'except', exceptions,
        'recommendation', recommendation, 'wcag', wcag,
        'examples', jsonb_build_array(jsonb_build_object('bad', bad, 'good', good))),
    'static', '1.0'
from (values
    ('A11Y-001', 'Изображение без текстовой альтернативы', 'MEDIUM',
        'У изображения нет текстовой альтернативы.', 'Без неё смысл изображения может потеряться при чтении экранным диктором.',
        'img и area без alt, либо input type=image без alt и ARIA-имени.',
        'Декоративный alt="", заданное ARIA-имя, презентационная роль, aria-hidden или spread.',
        'Добавьте описательный alt. Для декоративного изображения задайте alt="".', '1.1.1',
        '<img src={avatar} />', '<img src={avatar} alt="Аватар пользователя" />'),
    ('A11Y-002', 'Обработчик клика на неинтерактивном элементе', 'MEDIUM',
        'Неинтерактивный элемент обрабатывает клик без роли или поддержки клавиатуры.',
        'Пользователь клавиатуры или экранного диктора может пропустить действие.',
        'Неинтерактивный HTML-тег с onClick и без интерактивной роли, клавиатурного обработчика или обоих.',
        'Интерактивная роль вместе с клавиатурным обработчиком либо скрытый презентационный элемент.',
        'Используйте кнопку или ссылку. Для пользовательского элемента добавьте роль, фокус и обработку Enter и пробела.',
        '2.1.1, 4.1.2', '<div onClick={open}>Открыть</div>', '<button type="button" onClick={open}>Открыть</button>'),
    ('A11Y-003', 'Поле формы без подписи', 'MEDIUM',
        'У поля формы нет доступной подписи.', 'Подпись сообщает пользователю назначение поля.',
        'input, select или textarea без подписи. Placeholder не считается подписью.',
        'Поле внутри label, связанный htmlFor, ARIA-имя, title, скрытое поле, кнопочный тип input, aria-hidden или spread.',
        'Свяжите поле с видимым label или задайте aria-label.', '1.3.1, 3.3.2, 4.1.2',
        '<input type="email" placeholder="Email" />', '<label htmlFor="email">Email</label><input id="email" type="email" />'),
    ('A11Y-004', 'Кнопка или ссылка без доступного имени', 'MEDIUM',
        'Кнопка или ссылка с адресом не имеет доступного имени.',
        'Пользователь экранного диктора не узнает назначение кнопки или ссылки.',
        'button или a с href без ARIA-имени, title и текста в содержимом.',
        'Вложенный текст, выражение, содержательный alt изображения, aria-hidden или spread.',
        'Добавьте видимый текст, aria-label или отдельный текст для экранного диктора.', '4.1.2, 2.4.4',
        '<button><CloseIcon /></button>', '<button aria-label="Закрыть"><CloseIcon /></button>'),
    ('A11Y-005', 'Ссылка без адреса используется как кнопка', 'LOW',
        'Ссылка без реального адреса выполняет действие по клику.',
        'Без адреса ссылка может не попадать в порядок фокуса.',
        'Тег a с onClick и отсутствующим, пустым, # или javascript: href.',
        'Настоящий адрес, выражение в href либо одновременно role=button, tabIndex и клавиатурный обработчик.',
        'Используйте кнопку для действия, а ссылку — для перехода по реальному адресу.', '2.1.1',
        '<a href="#" onClick={logout}>Выйти</a>', '<button type="button" onClick={logout}>Выйти</button>'),
    ('A11Y-006', 'Положительный tabIndex', 'LOW',
        'Положительный tabIndex меняет естественный порядок фокуса.',
        'Порядок перехода по Tab может отличаться от расположения элементов на экране.',
        'Явное числовое значение tabIndex или tabindex больше нуля.',
        'Ноль, отрицательное значение или вычисляемое выражение.',
        'Расположите элементы в нужном порядке. Для включения элемента в порядок фокуса используйте tabIndex={0}.',
        '2.4.3', '<input aria-label="Логин" tabIndex={1} />', '<input aria-label="Логин" />')
) as rule(id, title, severity, description, rationale, conditions, exceptions, recommendation, wcag, bad, good);
