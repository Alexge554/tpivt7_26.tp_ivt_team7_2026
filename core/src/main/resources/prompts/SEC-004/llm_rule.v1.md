Режим оценки качества «только LLM»: статический анализатор не запускался. Найди в файле все места, где
непроверенные данные (ввод пользователя, параметры URL, ответ API) выводятся как HTML в обход экранирования:
dangerouslySetInnerHTML, присваивание innerHTML или outerHTML, insertAdjacentHTML, document.write,
bypassSecurityTrust* в Angular.

Не считай нарушением литералы, константы, доверенный контент, собранный при сборке, и значения, очищенные
DOMPurify.sanitize или sanitizeHtml.

findings: по одному элементу на нарушение; evidence — строка кода с выводом HTML, дословно. Если нарушений нет,
верни пустой findings.
