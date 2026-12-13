package com.craftinginterpreters.lox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.craftinginterpreters.lox.TokenType.*;

/*
program        → statement* EOF ;
declaration    → varDecl | statement;
varDecl        → "var" IDENTIFIER ( "=" expression )? ";" ;
statement      → exprStmt | printStmt | block | ifStmt | whileStmt | forStmt;
block          → "{" declaration* "}" ;
whileStmt      → "while" "(" expression ")" statement ;
ifStmt         → "if" "(" expression ")" statement
                 ( "else" statement )? ;
forStmt        → "for" "(" ( varDecl | exprStmt | ";" )
                 expression? ";"
                 expression? ")" statement ;
breakStmt      → "break" ";" ;
exprStmt       → expression ";" ;
printStmt      → "print" expression ";" ;
expression     → assignment ;
assignment     → IDENTIFIER "=" assignment | logic_or ;
logic_or       → logic_and ( "or" logic_and )* ;
logic_and      → equality ( "and" equality )* ;
equality       → comparison ( ( "!=" | "==" ) comparison )* ;
comparison     → term ( ( ">" | ">=" | "<" | "<=" ) term )* ;
term           → factor ( ( "-" | "+" ) factor )* ;
factor         → unary ( ( "/" | "*" ) unary )* ;
unary          → ( "!" | "-" ) unary
               | primary ;
primary        → NUMBER | STRING | "true" | "false" | "nil"
               | "(" expression ")"
               | IDENTIFIER;
*/

public class Parser {
  private static class ParseError extends RuntimeException {}
  private static final boolean SHOW_TRACE = false;
  private final List<Token> tokens;
  private boolean reportErrors = true;
  private int current = 0;
  private int traceDepth = 0;
  private int loopCount = 0;

  Parser(List<Token> tokens) {
    this.tokens = tokens;
  }

  List<Stmt> parse() {
    reportErrors = true;
    List<Stmt> statements = new java.util.ArrayList<>();
    while (!isAtEnd()) {
      statements.add(declaration());
    }
    return statements;
  }

  Expr parseExpression() {
    reportErrors = false;
    try {
      Expr expr = expression();
      if (isAtEnd()) {
        return expr;
      } else {
        return null;
      }
    } catch (ParseError error) {
      return null;
    }
  }

  private Stmt declaration() {
    try {
      if (match(VAR)) return varDeclaration();
      return statement();
    } catch (ParseError error) {
      synchronize();
      return null;
    }
  }

  private Stmt varDeclaration() {
    Token name = consume(IDENTIFIER, "Expect variable name.");

    Expr initializer = null;
    if (match(EQUAL)) {
      initializer = expression();
    }

    consume(SEMICOLON, "Expect ';' after variable declararion.");
    return new Stmt.Var(name, initializer);
  }

  private Stmt statement() {
    if (match(FOR)) return forStatement();
    if (match(IF)) return ifStatement();
    if (match(PRINT)) return printStatement();
    if (match(WHILE)) return whileStatement();
    if (match(LEFT_BRACE)) return new Stmt.Block(block());
    if (match(BREAK)) return breakStatement();
    return expressionStatement();
  }

  private Stmt forStatement() {
    consume(LEFT_PAREN, "Expect '(' after 'for'.");

    Stmt initialier;
    if (match(SEMICOLON)) {
      initialier = null;
    } else if (match(VAR)) {
      initialier = varDeclaration();
    } else {
      initialier = expressionStatement();
    }

    Expr condition = null;
    if (!check(SEMICOLON)) {
      condition = expression();
    }
    consume(SEMICOLON, "Expect ';' after loop condition.");

    Expr increment = null;
    if (!check(RIGHT_PAREN)) {
      increment = expression();
    }
    consume(RIGHT_PAREN, "Expect ')' after for clauses.");

    loopCount++;
    Stmt body = statement();
    try {
      if (increment != null) {
        body = new Stmt.Block(
          Arrays.asList(body, new Stmt.Expression(increment))
        );
      }
      if (condition == null) condition = new Expr.Literal(true);
      body = new Stmt.While(condition, body);
      if (initialier != null) {
        body = new Stmt.Block(Arrays.asList(initialier, body));
      }
    } finally {
      loopCount--;
    }
    loopCount--;
    return body;
  }

  private Stmt ifStatement() {
    consume(LEFT_PAREN, "Expect '(' after if condition.");
    Expr condition = expression();
    consume(RIGHT_PAREN, "Expect ')' after if condition.");

    Stmt thenBranch = statement();
    Stmt elseBranch = null;
    if (match(ELSE)) {
      elseBranch = statement();
    }

    return new Stmt.If(condition, thenBranch, elseBranch);
  }

  private Stmt printStatement() {
    Expr value = expression();
    consume(SEMICOLON, "Expect ';' after value.");
    return new Stmt.Print(value);
  }

  private Stmt breakStatement() {
    Token breakToken = previous();
    consume(SEMICOLON, "Expect ';' after break.");
    if (loopCount == 0) {
      error(breakToken, "Can't use 'break' outside of a loop.");
    }
    return new Stmt.Break(breakToken);
  }

  private Stmt whileStatement() {
    consume(LEFT_PAREN, "Expect '(' after 'while'.");
    Expr condition = expression();
    consume(RIGHT_PAREN, "Expect ')' after condition.");
    loopCount++;
    Stmt body;
    try {
      body = statement();
    } finally {
      loopCount--;
    }
    return new Stmt.While(condition, body);
  }

  private Stmt expressionStatement() {
    Expr expr = expression();
    consume(SEMICOLON, "Expect ';' after expression.");
    return new Stmt.Expression(expr);
  }

  private List<Stmt> block() {
    List<Stmt> statements = new ArrayList<>();
    while (!check(RIGHT_BRACE) && !isAtEnd()) {
      statements.add(declaration());
    }
    consume(RIGHT_BRACE, "Expect '}' after block.");
    return statements;
  }

  private Expr expression() {
    traceEnter("expression");
    traceExit("expression");
    return assignment();
  }

  private Expr or() {
    Expr expr = and();
    while (match(OR)) {
      Token operator = previous();
      Expr right = and();
      expr = new Expr.Logical(expr, operator, right);
    }
    return expr;
  }

  private Expr and() {
    Expr expr = equality();
    while (match(AND)) {
      Token operator = previous();
      Expr right = equality();
      expr = new Expr.Logical(expr, operator, right);
    }
    return expr;
  }

  private Expr assignment() {
    traceEnter("assignment");
    Expr expr = or();

    if (match(EQUAL)) {
      Token equals = previous();
      Expr value = assignment();

      if (expr instanceof Expr.Variable) {
        Token name = ((Expr.Variable)expr).name;
        traceExit("assignment");
        return new Expr.Assign(name, value);
      }

      error(equals, "Invalid assignment target.");
    }

    traceExit("assignment");
    return expr;
  }

  private Expr equality() {
    traceEnter("equality");
    Expr expr = comparison();

    while (match(BANG_EQUAL, EQUAL_EQUAL)) {
      Token operator = previous();
      Expr right = comparison();
      expr = new Expr.Binary(expr, operator, right);
    }

    traceExit("equality");
    return expr;
  }

  private boolean match(TokenType... types) {
    for (TokenType type : types) {
      if (check(type)) {
        advance();
        return true;
      }
    }

    return false;
  }

  private boolean check(TokenType type) {
    if (isAtEnd()) return false;
    return peek().type == type;
  }

  private Token advance() {
    if (!isAtEnd()) current++;
    return previous();
  }

  private boolean isAtEnd() {
    return peek().type == EOF;
  }

  private Token peek() {
    return tokens.get(current);
  }

  private Token previous() {
    return tokens.get(current - 1);
  }

  private Expr comparison() {
    traceEnter("comparison");
    Expr expr = term();

    while (match(GREATER, GREATER_EQUAL, LESS, LESS_EQUAL)) {
      Token operator = previous();
      Expr right = term();
      expr = new Expr.Binary(expr, operator, right);
    }

    traceExit("comparison");
    return expr;
  }

  private Expr term() {
    traceEnter("term");
    Expr expr = factor();

    while (match(MINUS, PLUS)) {
      Token operator = previous();
      Expr right = factor();
      expr = new Expr.Binary(expr, operator, right);
    }

    traceExit("term");
    return expr;
  }

  private Expr factor() {
    traceEnter("factor");
    Expr expr = unary();

    while (match(SLASH, STAR)) {
      Token operator = previous();
      Expr right = unary();
      expr = new Expr.Binary(expr, operator, right);
    }

    traceExit("factor");
    return expr;
  }

  private Expr unary() {
    traceEnter("unary");
    if (match(BANG, MINUS)) {
      Token operator = previous();
      Expr right = unary();
      Expr result = new Expr.Unary(operator, right);
      traceExit("unary");
      return result;
    }

    Expr result = primary();
    traceExit("unary");
    return result;
  }

  private Expr primary() {
    traceEnter("primary");
    if (match(FALSE)) {
      Expr result = new Expr.Literal(false);
      traceExit("primary");
      return result;
    }
    if (match(TRUE)) {
      Expr result = new Expr.Literal(true);
      traceExit("primary");
      return result;
    }
    if (match(NIL)) {
      Expr result = new Expr.Literal(null);
      traceExit("primary");
      return result;
    }

    if (match(NUMBER, STRING)) {
      Expr result = new Expr.Literal(previous().literal);
      traceExit("primary");
      return result;
    }

    if (match(LEFT_PAREN)) {
      Expr expr = expression();
      consume(RIGHT_PAREN, "Expect ')' after expression.");
      Expr result = new Expr.Grouping(expr);
      traceExit("primary");
      return result;
    }
    if (match(IDENTIFIER)) {
      return new Expr.Variable(previous());
    }

    throw error(peek(), "Expect expression.");
  }

  private Token consume(TokenType type, String message) {
    if (check(type)) return advance();

    throw error(peek(), message);
  }

  private ParseError error(Token token, String message) {
    if (reportErrors) {
      Lox.error(token, message);
    }
    return new ParseError();
  }

  private void traceEnter(String function) {
    if (SHOW_TRACE) {
      System.out.println("  ".repeat(traceDepth) + "> " + function + " | next = " + peek());
      traceDepth++;
    }
  }

  private void traceExit(String function) {
    if (SHOW_TRACE) {
      traceDepth--;
      System.out.println("  ".repeat(traceDepth) + "< " + function + " | next = " + peek());
    }
  }

  private void synchronize() {
    advance();

    while (!isAtEnd()) {
      if (previous().type == SEMICOLON) return;

      switch (peek().type) {
        case CLASS:
        case FUN:
        case VAR:
        case FOR:
        case IF:
        case WHILE:
        case PRINT:
        case RETURN:
          return;
      }

      advance();
    }
  }
}
