(ns clo.compile
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clo.output :as output]
            [clo.operators :as operators]
            [clo.reader :as reader]
            [clo.spec :as spec]
            [clo.syntax :as syntax]))

(def ^:dynamic *dialect* nil)
(def ^:dynamic *form* nil)

(defn require-form [ok message form]
  (when-not ok (throw (ex-info message {:form form}))))

(defn emit-handler [handler [head & args :as form]]
  (try (binding [*form* form] (apply handler args))
       (catch Exception e
         ;; Babashka can report a plain Exception for a multi-arity handler.
         (if (or (instance? clojure.lang.ArityException e)
                 (re-matches #"Cannot call .* with \d+ arguments" (or (ex-message e) "")))
           (throw (ex-info (str "Invalid call " head " with " (count args) " arguments") {:form form} e))
           (throw e)))))

(declare reserved dialect)

(defn expr [x]
  (cond
    (reader/numeric-literal? x) (:text x)
    (symbol? x) ((:identifier *dialect*) x)
    (seq? x)
    (let [head (first x)
          handler (get-in *dialect* [:expressions head])]
      (cond
        handler (emit-handler handler x)
        (or (get-in *dialect* [:statements head]) (get-in *dialect* [:module head]))
        (throw (ex-info (str head " cannot produce a value") {:form x}))
        (reserved head)
        (throw (ex-info (str head " is unavailable in " (name (:id *dialect*)))
                        {:form x :dialect (:id *dialect*)}))
        :else (binding [*form* x] ((:call *dialect*) head (rest x)))))
    (:literal *dialect*) ((:literal *dialect*) x)
    :else (throw (ex-info "Expected an expression" {:form x}))))

(defn emit-bindings [scope form]
  (binding [*form* form]
    (str/join "\n" (map #((:declaration *dialect*) scope %) (syntax/storage-bindings form *dialect*)))))

(defn statement [form]
  (if (and (:declaration *dialect*) (syntax/decl-form? form))
    (emit-bindings :local form)
    (do (require-form (seq? form) "Expected a statement" form)
        (if-let [handler (get-in *dialect* [:statements (first form)])]
          (emit-handler handler form)
          (let [value (expr form)]
            (when-let [validate (:check-call *dialect*)] (validate form))
            (str value (:end *dialect*)))))))

(defn definition [form]
  (let [handler (when (seq? form) (get-in *dialect* [:module (first form)]))]
    (require-form handler "Expected a definition" form)
    (emit-handler handler form)))

(defn compile-forms [dialect forms]
  (require-form (seq forms) "Expected a definition" forms)
  (binding [*dialect* dialect]
    (if-let [fragment (:fragment dialect)]
      (fragment forms)
      (syntax/fragment definition forms))))

;; Dialects are trusted compiler code. Only the source goes through the data reader.
(defn language-file [name] (fs/file spec/root "langs" name))
(defn load-dialect-file [file]
  (let [language (load-file (str file))
        guide (str (fs/strip-ext file) ".md")]
    (if (and (:id language) (fs/exists? guide))
      (operators/install language (operators/read-table guide) (fn [] *form*))
      language)))

(defn load-language [stem]
  (load-dialect-file (language-file (str stem ".clj"))))

;; Load helpers before the languages that require them.
(def language-names
  ["_common" "_c_types" "c" "cpp" "objc" "objcpp" "header" "_shader" "glsl"
   "metal" "csharp" "java" "kotlin" "swift" "_scripts" "lua" "python" "javascript" "css"
   "_markup" "plist" "html"])

(def dialects
  (into {} (for [stem language-names
                 :let [language (load-language stem)]
                 :when (not (str/starts-with? stem "_"))
                 id (cons (:id language) (:aliases language))]
             [id (assoc language :id id)])))

(defn read-forms [source kind]
  (reader/read-forms dialects source kind))

(defn read-module [source]
  (syntax/read-module dialects read-forms source))

(defn compile-source [dialect text]
  (let [id (:id dialect)]
    (compile-forms dialect (reader/read-forms (assoc dialects id dialect) text id))))

;; Native punctuation is reserved from declarations; word operators stay local.
(def reserved
  (into clo.common/core-forms
        (concat
          (for [d (vals dialects), head (keys (:operators d))
                :when (or (:postfix (get (:operators d) head))
                          (re-matches #"[!#%&*+./:<=>?@^|~-]+" head))]
            (symbol head))
          (for [d (vals dialects), context [:statements :module :expressions]
                op (keys (context d))
                :when (qualified-symbol? op)]
            op))))

(defn dialect [kind]
  (or (dialects kind) (throw (ex-info (str "Unknown output " kind) {}))))

(defn emit [kind forms options]
  (binding [*dialect* (dialect kind)]
    (syntax/emit-forms *dialect* forms options)))

(defn compile-module [module filename options]
  (syntax/compile-module (keys dialects) emit module filename options))
(def standalone (partial output/standalone dialect read-module compile-module))
(def compile! (partial output/compile! standalone))

(defn fragment! [config source]
  (let [dialect (case (fs/extension config)
                  "clj" (load-dialect-file config)
                  "md" (load-dialect-file (str (fs/strip-ext config) ".clj"))
                  (dialect (keyword config)))
        text (slurp source)]
    (try (print (compile-source dialect text))
         (catch clojure.lang.ExceptionInfo e
           (throw (ex-info (output/diagnostic source text e) (ex-data e) e))))))

(defn main []
  (output/run-cli
    (fn []
      (let [[flags [input dest & extra]] (split-with #{"--debug" "--check"} *command-line-args*)]
        (require-form (and dest (not extra))
                      "Usage: bb compile DIALECT SOURCE | [--debug] [--check] MODULE DIR" nil)
        (if (= "clo" (fs/extension input))
          (compile! input dest (set flags))
          (do (require-form (empty? flags) "Flags require a module and output directory" input)
              (fragment! input dest)))))))
