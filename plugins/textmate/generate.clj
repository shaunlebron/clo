(require '[babashka.fs :as fs]
         '[cheshire.core :as json]
         '[clojure.string :as str])

(def root (fs/parent (fs/absolutize *file*)))
(def vocabulary
  (into {} (for [line (str/split-lines (slurp (fs/file root "../words.txt")))
                 :let [[group & words] (str/split line #"\s+")]]
             [group words])))

;; Share supported form names, leaving native types and literals unclassified.
(defn escape-word [word]
  (str/replace word #"[.*+?^${}()|\[\]\\]" #(str "\\" %)))

(def forms {"Declaration" "keyword.declaration.clo"
            "Control" "keyword.control.clo"
            "Builtin" "keyword.other.clo"})

(def container-patterns [{:include "#modifiers"} {:include "$self"}])

(def member-patterns
  [{:name "variable.other.member.clo" :match "(?:[?!]?\\.|->)[A-Za-z_]\\w*"}
   {:name "variable.other.member.clo" :match "(?<=\\w)::?[A-Za-z_][\\w?!-]*"}
   {:name "variable.other.member.clo" :match "(?<=\\w)\\.(?=[\\s,)]|$)"}])

(defn region [begin end scope]
  {:begin begin :end end
   :beginCaptures {"0" {:name scope}}
   :endCaptures {"0" {:name "punctuation.section.clo"}}
   :patterns container-patterns})

;; The pipe introduces modifiers by position, without a native keyword list.
(def modifiers
  {:begin "(?<!\\S)\\|(?=\\s|$)"
   :beginCaptures {"0" {:name "punctuation.separator.clo"}}
   :end "(?=[=,:\\[\\]{}()])"
   :applyEndPatternLast true
   :patterns
   [{:include "#comment"}
    {:include "#annotation"}
    {:begin "(\\()(private|fileprivate|internal|package|public|unowned|nonisolated|__attribute__|__declspec|__asm__)(?=\\s|\\))"
     :end "\\)"
     :beginCaptures {"1" {:name "punctuation.section.clo"}
                     "2" {:name "keyword.declaration.modifier.clo"}}
     :endCaptures {"0" {:name "punctuation.section.clo"}}
     :patterns [{:name "keyword.declaration.modifier.clo" :match "[A-Za-z_][\\w/-]*"}
                {:include "$self"}]}
    {:name "keyword.declaration.modifier.clo" :match "[A-Za-z_][\\w/-]*"}]})

(defn form-region [[group scope]]
  {:begin (str "(\\()[ \\t,]*(" (str/join "|" (map escape-word (sort (vocabulary group))))
               ")(?=[:\\s,()\\[\\]{};]|$)")
   :end "\\)"
   :beginCaptures {"1" {:name "punctuation.section.clo"} "2" {:name scope}}
   :endCaptures {"0" {:name "punctuation.section.clo"}}
   :patterns container-patterns})

(def grammar
  {:name "Clo" :scopeName "source.clo" :fileTypes ["clo"]
   :repository
   {:modifiers modifiers
    :comment {:name "comment.line.semicolon.clo" :begin ";" :end "$"}
    :annotation
    {:patterns [(region "@\\([A-Za-z_][\\w.]*" "\\)" "storage.type.annotation.clo")
                {:name "storage.type.annotation.clo" :match "@[A-Za-z_][\\w.]*"}]}}
   :patterns
   (vec (concat
          [{:include "#comment"}
           {:name "string.quoted.double.clo" :begin "[@L#]?\"" :end "\""
            :patterns [{:name "constant.character.escape.clo" :match "\\\\."}]}
           {:name "keyword.control.module.clo" :match "#clo(?=\\s|$)"}
           {:begin "(##\\()([A-Za-z_][\\w-]*)?" :end "\\)"
            :beginCaptures {"0" {:name "keyword.control.directive.clo"}}
            :endCaptures {"0" {:name "punctuation.section.clo"}}
            :patterns [{:include "$self"}]}
           (region "#\\?@?\\(|#\\(" "\\)" "keyword.control.reader.clo")
           (region "#\\[" "\\]" "keyword.control.reader.clo")
           {:name "keyword.operator.reader.clo" :match "#\\*\\*?|#&|'"}
           {:include "#annotation"}]
          (map form-region (sort forms))
          member-patterns
          [{:begin "(\\()[ \\t,]*((?:__)?[-+*/%<>=!&|?^~]+)(?=[\\s,()\\[\\]{};]|$)"
            :end "\\)"
            :beginCaptures {"1" {:name "punctuation.section.clo"}
                            "2" {:name "keyword.operator.clo"}}
            :endCaptures {"0" {:name "punctuation.section.clo"}}
            :patterns [{:include "$self"}]}
           (assoc (region "\\(" "\\)" "punctuation.section.clo")
                  :patterns [{:name "entity.name.function.clo"
                              :match "(?<=\\()[A-Za-z_][\\w!?*/=-]*(?=[:\\s,()\\[\\]{};]|$)"}
                             {:include "#modifiers"}
                             {:include "$self"}])
           (region "\\[" "\\]" "punctuation.section.clo")
           (region "\\{" "\\}" "punctuation.section.clo")
           (assoc-in (region "<(?=[A-Za-z_])" ">" "punctuation.definition.generic.clo")
                     [:endCaptures "0" :name] "punctuation.definition.generic.clo")
           {:name "constant.other.keyword.clo" :match "(?<![\\w?!:]):[A-Za-z_][\\w/-]*\\??|:<>"}
           {:name "keyword.declaration.type.clo" :match "(?<!:):(?!:)(?=\\s|[<(\\[{\"]|$)"}
           {:name "punctuation.separator.clo" :match ":|,"}
           {:name "constant.numeric.clo"
            :match "(?<![\\w?!*/-])[+-]?(?:0[xX][a-fA-F0-9_]+|0[bB][01_]+|(?:[0-9][0-9_]*(?:\\.[0-9_]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)[uUlLfFdD]*(?![\\w?!*/-])"}
           {:name "keyword.operator.clo"
            :match "(?:__)?[-+*/%<>=!&|?^~]+(?=[\\s,()\\[\\]{};]|$)"}
           ;; Consume whole names so builtin suffixes and digits stay ordinary.
           {:match "(?:(?![?!]?\\.|->)[^\\s,;\"()\\[\\]{}<>^#:@'])+"}]))})

(def target (fs/file root "syntaxes/clo.tmLanguage.json"))
(def generated (str (json/generate-string grammar {:pretty true}) "\n"))
(if (= ["--check"] *command-line-args*)
  (when-not (and (fs/exists? target) (= generated (slurp target)))
    (binding [*out* *err*] (println "Stale TextMate grammar; run bb plugins/textmate/generate.clj"))
    (System/exit 1))
  (do (fs/create-dirs (fs/parent target))
      (spit target generated)))
