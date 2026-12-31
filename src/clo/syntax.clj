(ns clo.syntax
  "Shared name checks, control flow and module assembly."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [clo.reader :as reader]
            [clo.substitutions :as substitutions]))

(defn check [ok message form]
  (when-not ok (throw (ex-info (str message " in " (pr-str form)) {:form form}))))

(defn identifier [x]
  (check (and (simple-symbol? x) (re-matches #"[a-zA-Z_][a-zA-Z0-9_-]*" (name x)))
         "Invalid identifier" x)
  (str/replace (name x) "-" "_"))

(defn check-fresh [env x]
  (check (not (some #{(identifier x)} (map identifier env))) "Duplicate variable" x))

;; Expand to ordinary Clo branches so each test runs at most once.
(defn expand-cond [[_ & clauses :as form] value?]
  (check (and (seq clauses) (even? (count clauses))) "Expected cond test/branch pairs" form)
  (let [pairs (partition 2 clauses)
        fallback? (= :else (first (last pairs)))]
    (check (not-any? #(= :else (first %)) (butlast pairs)) "Expected :else last in cond" form)
    (check (or fallback? (not value?)) "Expected a final :else value in cond" form)
    (reduce (fn [tail [test branch]]
              (cond
                (= test :else) branch
                (= tail ::no-branch) (with-meta (list 'when test branch) (meta form))
                :else (with-meta (list 'if test branch tail) (meta form))))
            ::no-branch (reverse pairs))))

(defn suffix [kind] (str "." (name kind)))

(defn decl-form? [form]
  (and (seq? form) (= 'decl (first form))))

(defn decl-vec? [x]
  (and (vector? x) (some #{:clo/type '| '=} x)))

;; Keep the start index for field spacing and diagnostics.
(defn declaration-groups [items]
  (let [commas (::reader/commas (meta items))
        bounds (concat [0] commas [(count items)])]
    (when (or (seq items) (seq commas))
      (for [[start end] (partition 2 1 bounds)]
        (do (check (< start end) "Expected a declaration between commas" items)
            (with-meta (subvec items start end) {::start start}))))))

(defn end-declaration [items tail]
  (check (empty? tail) "Separate declarations with a comma" items))

(defn untyped-parameters [items]
  (check (vector? items) "Expected a parameter vector" items)
  (check (= (seq (::reader/commas (meta items))) (seq (range 1 (count items))))
         "Use one comma between parameters" items)
  items)

;; A substitution or reader conditional can leave an empty modifier list.
(defn split-modifiers [items & [extra?]]
  (if (= '| (first items))
    (let [[mods tail] (split-with #(or (reader/modifier-annotation? %)
                                       (and (simple-symbol? %) (re-matches #"[A-Za-z_][\w-]*" (name %)))
                                       (and extra? (extra? %))) (rest items))]
      (check (not= '| (first tail)) "Repeated modifier separator" items)
      [(mapv #(if (symbol? %) (keyword %) %) mods) tail])
    [[] items]))

(defn modifier-words [mods] (remove reader/modifier-annotation? mods))

(defn modifier-prefix
  ([mods] (modifier-prefix mods nil))
  ([mods annotation]
   (apply str (for [m mods]
                (str (if (reader/modifier-annotation? m) (annotation (::reader/annotation (meta m))) (name m)) " ")))))

(defn named [[id & more]]
  (check (simple-symbol? id) "Expected a declaration name before modifiers" id)
  (let [[mods tail] (split-modifiers more)]
    [id mods tail]))

(defn captures [items parse-target]
  (check (vector? items) "Expected a capture vector" items)
  (let [entries (mapv (fn [[target & more :as group]]
                        (let [[mods init] (split-modifiers more)]
                          (check (or (empty? init) (and (= '= (first init)) (= 2 (count init))))
                                 "Expected one capture per comma group with an optional initializer" group)
                          (assoc (parse-target target) :mods mods :init? (boolean (seq init))
                                 :value (second init) :group group)))
                      (declaration-groups items))
        names (keep :id entries)]
    (check (= (count names) (count (set names))) "Duplicate capture" items)
    entries))

(defn typed-name [[id & more]]
  (check (simple-symbol? id) "Expected a declaration name before modifiers" id)
  (let [typed? (= :clo/type (first more))
        [annotation more] (split-at (if typed? 2 0) more)
        [mods tail] (split-modifiers more)]
    (check (or (not typed?) (and (second annotation) (not (keyword? (second annotation)))
                                 (not= '| (second annotation))))
           "Expected a type after :" annotation)
    (check (not= :clo/type (first tail)) "Place modifiers after the type" tail)
    [id mods (concat annotation tail)]))

(defn bindings [items & [dialect]]
  (for [group (declaration-groups items)
        :let [_ (check (seq group) "Expected a declaration between commas" items)
              [names tail] (split-with #(not (or (keyword? %) (#{'= '|} %))) group)
              typed? (= :clo/type (first tail))
              t (when typed? (second tail))
              [mods init] (split-modifiers (if typed? (drop 2 tail) tail)
                                           (:specifier? dialect))
              initialized? (boolean (seq init))
              _ (check (and (seq names) (or dialect (empty? mods))
                            (or (not typed?) (and t (not (#{'= '|} t)) (not (keyword? t)))))
                       "Expected names, an optional type and then modifiers" items)
              _ (check (or (not initialized?) (and (= '= (first init)) (= 2 (count init))))
                       "Use = before an initializer and commas between declarations" items)
              _ (check (or (not (next names))
                           (and t (not initialized?) (every? simple-symbol? names)
                                (apply distinct? names)))
                       "Only uninitialized names can share a type. Separate declarations with commas" items)
              words (modifier-words mods)
              _ (check (= (count words) (count (set words))) "Repeated qualifier" items)]
        n names]
    {:mods mods :target n :type t :init? initialized? :value (second init)}))

(defn storage-bindings [[_ items & more :as form] dialect]
  (check (and (vector? items) (seq items) (empty? more))
         "Expected one nonempty declaration vector in (decl [...])" form)
  (bindings items dialect))

(defn binding-items [{:keys [target type init? value]}]
  (cond-> [target] type (conj :clo/type type) init? (conj value)))

(defn name-vector? [names]
  (and (vector? names) (every? simple-symbol? names)))

;; Like :refer, this describes dependencies without opening files or binding names.
(defn check-globals [entries]
  (check (and (vector? entries) (seq entries))
         "Expected a nonempty vector of :globals entries" entries)
  (doseq [entry entries]
    (check (and (vector? entry) (string? (first entry)) (not (str/blank? (first entry)))
                (#{3 5} (count entry)))
           "Expected a filename string and :reads or :writes lists" entry)
    (let [pairs (partition 2 (rest entry))]
      (check (apply distinct? (map first pairs)) "Duplicate access key" entry)
      (doseq [[access names] pairs]
        (check (and (#{:reads :writes} access) (name-vector? names))
               "Expected :reads or :writes followed by a vector of unqualified names" entry)))))

;; Only settings interpret these names as data. In code they stay substitutable.
(defn settings [form]
  (walk/postwalk-replace {(symbol "true") true (symbol "false") false (symbol "nil") nil} form))

(defn module-header [read-forms source]
  (if-let [[config body] (substitutions/header source)]
    [config body]
    (let [[decl] (read-forms source ::reader/header)
          opts (when (seq? decl) (nth decl 2 nil))]
      (check (and (seq? decl) (= 'ns (first decl)) (simple-symbol? (second decl))
                  (#{3 4} (count decl)) (map? opts) (contains? opts :outputs))
             "Expected (ns name {:outputs [...]} ...) with an optional :globals clause" decl)
      (when (= 4 (count decl))
        (let [clause (last decl)]
          (check (and (seq? clause) (= :globals (first clause))) "Expected a :globals clause" clause)
          (check-globals (vec (rest clause)))))
      [{:langs (:outputs opts) :opts (settings (dissoc opts :outputs))} source decl])))

(defn read-module [languages read-forms source]
  (let [[{:keys [langs subs opts] :or {opts {}} :as config} source decl]
        (module-header read-forms source)]
    (check (and (vector? langs) (seq langs) (every? languages langs)
                (= (count langs) (count (set langs))))
           "Expected distinct supported outputs" (or decl config))
    (when (contains? config :globals) (check-globals (:globals config)))
    (check (map? opts) "Expected an :opts map" config)
    (doseq [[kind settings] opts]
      (let [validate (get-in languages [kind :check-options])]
        (check (and (some #{kind} langs) validate (map? settings)) "Unsupported output options" config)
        (validate settings)))
    (let [tables (substitutions/tables languages langs subs)
          body-for (fn [kind]
                     (let [language (languages kind)
                           rules (get tables kind)
                           body (cond
                                  decl (rest (read-forms source kind))
                                  (empty? rules) (read-forms source kind)
                                  :else (substitutions/expand rules
                                          (reader/read-forms languages source kind (substitutions/aliases rules))
                                          (contains? (:expressions language) 'clo/->)
                                          (:type-arguments language {})))]
                       (check (seq body) "Empty module" (or decl config))
                       (when-let [validate (:check-module language)] (validate language decl body))
                       body))]
      (assoc opts :outputs langs :namespace (second decl) :forms (zipmap langs (map body-for langs))))))

(defn module-stem [formats {:keys [namespace outputs]} filename]
  (let [stem (fs/strip-ext (fs/file-name filename))
        suffix (when (= 1 (count outputs)) (suffix (first outputs)))
        target-suffix (fn [s] (some #(when (str/ends-with? s %) %) (map clo.syntax/suffix formats)))]
    (doseq [[label s] [["filename" stem] ["namespace" (some-> namespace str)]] :when s]
      (check (= suffix (target-suffix s))
             (if suffix
               (str "Expected " label " ending in " suffix (when (= label "filename") (str "." (fs/extension filename))))
               (str "Omit the target extension from the " label " for multiple outputs"))
             s))
    (if suffix (fs/strip-ext stem) stem)))

(defn register-names [ctx {:keys [globals function arity]} overloads?]
  (let [names (reduce (fn [env x] (check-fresh env x) (conj env x)) (:globals ctx) globals)]
    (when function
      (check-fresh names function)
      (check (or overloads?
                 (not (some #(= (identifier function) (identifier %)) (keys (:functions ctx)))))
             "Duplicate function" function))
    (cond-> (assoc ctx :globals names)
      function (assoc-in [:functions function] arity))))

(defn blank-lines [n]
  (when n (apply str (repeat n "\n"))))

(defn spacing [previous form]
  ;; A grouped declaration can expand into several forms with the same span.
  (when (not= (:row (meta previous)) (:row (meta form)))
    (blank-lines (or (::reader/blank-lines (meta form)) (::reader/after (meta previous))))))

(defn gap-at [items i]
  (blank-lines (get-in (meta items) [::reader/gaps i])))

(defn field-spacing [items group field]
  (let [start (::start (meta group))]
    (when (pos? start)
      (or (gap-at items start)
          (blank-lines (::reader/blank-lines (meta field)))))))

(defn spaced [forms codes]
  (map (fn [i previous form code]
         (str (when (pos? i) (or (gap-at forms i) (spacing previous form))) code))
       (range) (cons nil forms) forms codes))

(defn lines [emit forms]
  (str/join "\n" (spaced forms (map emit forms))))

(defn fragment [emit forms]
  (str (lines emit forms) "\n"))

(defn emit-forms [{:keys [definition prepare valid-module? overloads? declared-name]} forms options]
  (let [forms (prepare forms options)
        ctx {:options options :globals #{} :functions {}
             :single? (= 1 (count forms))
             :declared (when declared-name (into #{} (keep declared-name) forms))}]
    (check (valid-module? forms) "Expected a function, declaration or header" forms)
    (loop [[form & more :as remaining] forms, ctx ctx, output [], previous nil]
      (if-not (seq remaining)
        (apply str output)
        (let [result (definition ctx form)
              ctx (register-names ctx result overloads?)
              f (:function result)]
          (if (and f (:only options) (not ((:only options) f)))
            (recur more ctx output previous)
            (let [code (if (map? result) (:code result) result)]
              (recur more ctx (conj output (when previous (spacing previous form)) code) form))))))))

(defn compile-module
  "Validate all requested outputs before the caller writes any files."
  [formats emit {:keys [outputs forms] :as module} filename options]
  (let [stem (if (:standalone options)
               (module-stem formats module filename)
               (fs/strip-ext (fs/file-name filename)))]
    (mapv (fn [kind]
            {:kind kind :filename (str stem (suffix kind))
             :code (try (emit kind (forms kind) (assoc options :dialect-options (get module kind)))
                        (catch clojure.lang.ExceptionInfo e
                          (throw (ex-info (str kind " " (ex-message e))
                                          (assoc (ex-data e) :output kind) e))))})
          outputs)))
